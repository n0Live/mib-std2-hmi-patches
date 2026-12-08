"""Host integration tests of the real receiver main with simulated devices.
No QNX or automotive hardware is exercised by these tests.
"""
import json
import os
import signal
import subprocess
import sys
import time
import unittest
import uuid
from pathlib import Path

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'tools'))
from awd_state import SnapshotReader,read_slots

PROGRAM=ROOT/'.cache/awd-receiver/awd-receiver-host'


class ProcessTests(unittest.TestCase):
    def setUp(self):
        self.prefix='/tmp/awd-test-'+uuid.uuid4().hex
        self.process=None

    def tearDown(self):
        if self.process and self.process.poll() is None:
            subprocess.run([str(PROGRAM),'--stop',self.prefix],capture_output=True)
            try:self.process.communicate(timeout=3)
            except subprocess.TimeoutExpired:self.process.kill();self.process.communicate()
        for path in Path('/tmp').glob(Path(self.prefix).name+'-*'):
            if path.is_dir():path.rmdir()
            else:path.unlink()

    def launch(self,debug=False,**extra):
        mode = '--run-debug' if debug else '--run'
        self.process=subprocess.Popen([str(PROGRAM),mode,self.prefix,'3'],
                                      env=dict(os.environ,**extra),stdout=subprocess.PIPE,stderr=subprocess.PIPE)

    def wait_for(self,predicate,timeout=2):
        end=time.monotonic()+timeout
        while time.monotonic()<end:
            data=read_slots(self.prefix)
            if data and predicate(data):return data
            time.sleep(0.02)
        self.fail('Snapshot condition timed out')

    def test_selftest_clock_and_files_without_devices(self):
        result=subprocess.run([str(PROGRAM),'--self-test',self.prefix],capture_output=True,text=True,timeout=3)
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertEqual(result.stdout,'')
        self.assertIn('PASS ABI',Path(self.prefix+'-selftest.txt').read_text())
        state=read_slots(self.prefix)
        self.assertFalse(state['running'])
        self.assertFalse(state['allrad']['seen'])
        self.assertFalse(Path(self.prefix+'-pid').exists())

    def test_live_heartbeat_duplicate_start_stop_and_bounded_logs(self):
        self.launch(debug=True)
        state=self.wait_for(lambda d:d['wheels']['fresh'] and d['sequence']>=3)
        self.assertTrue(state['allrad']['fresh'])
        self.assertTrue(state['esp_inertial']['fresh'])
        self.assertEqual(state['esp_inertial']['lateral_g'], -0.05)
        self.assertEqual(state['esp_inertial']['longitudinal_mps2'], 0.1875)
        self.assertEqual(state['esp_inertial']['yaw_sign_raw'], 1)
        self.assertEqual(state['capture_mode'],'simulation')
        self.assertEqual(state['wheels']['speed_kmh'],[None]*4)
        duplicate=subprocess.run([str(PROGRAM),'--run',self.prefix,'1'],capture_output=True,text=True,timeout=2)
        self.assertEqual(duplicate.returncode,20)
        reader=SnapshotReader(self.prefix)
        self.assertFalse(reader.poll()['receiver_alive'])
        time.sleep(0.15)
        self.assertTrue(reader.poll()['receiver_alive'])
        self.process.send_signal(signal.SIGHUP)
        time.sleep(0.12)
        self.assertIsNone(self.process.poll())
        subprocess.run([str(PROGRAM),'--stop',self.prefix],check=True,capture_output=True)
        stdout,stderr=self.process.communicate(timeout=3)
        self.assertEqual(self.process.returncode,0,stderr)
        self.assertEqual(stdout,b'')
        state=read_slots(self.prefix)
        self.assertFalse(state['running'])
        self.assertFalse(state['allrad']['fresh'])
        self.assertIsNone(state['allrad']['nominal_command_percent'])
        self.assertFalse(Path(self.prefix+'-pid').exists())
        archives=list(Path('/tmp').glob(Path(self.prefix).name+'-events-*.ndjson'))
        self.assertEqual(len(archives),2)
        for path in archives:
            self.assertLessEqual(path.stat().st_size,1024)
            for line in path.read_text().splitlines():self.assertIn('observed_monotonic_ns',json.loads(line))

    def test_frozen_source_does_not_renew_data(self):
        self.launch(AWD_SIM_FREEZE_MS='100')
        state=self.wait_for(lambda d:d['allrad']['seen'] and d['wheels']['seen'])
        seen=state['allrad']['observations']
        time.sleep(1.25)
        state=read_slots(self.prefix)
        self.assertTrue(state['running'])
        self.assertFalse(state['allrad']['fresh'])
        self.assertFalse(state['wheels']['fresh'])
        self.assertIsNone(state['allrad']['nominal_command_percent'])
        self.assertEqual(state['wheels']['speed_kmh'],[None]*4)
        self.assertIn('last_nominal_command_percent', state['allrad'])
        self.assertNotIn('last_payload_hex', state['allrad'])
        self.assertNotIn('stats', state)
        self.assertFalse(list(Path('/tmp').glob(Path(self.prefix).name+'-events-*.ndjson')))
        self.assertLessEqual(state['allrad']['observations'],seen+1)

    def test_watchdog_ends_a_receiver_that_cannot_publish(self):
        self.launch(AWD_SIM_STALL='1')
        state=self.wait_for(lambda d:d['sequence']>=1)
        self.process.communicate(timeout=4)
        self.assertEqual(self.process.returncode,-signal.SIGALRM)
        self.assertEqual(read_slots(self.prefix)['pid'],state['pid'])
        self.assertTrue(Path(self.prefix+'-pid').exists())

    def test_reference_reader_expires_moving_grade(self):
        self.launch()
        state=self.wait_for(lambda d:d['sequence']>=1)
        self.process.communicate(timeout=4)
        state['moving_grade'].update(fresh=True,age_ms=0,sine_ppm=10000)
        for suffix in ('-state-0.json','-state-1.json'):
            Path(self.prefix+suffix).write_text(json.dumps(state))
        reader=SnapshotReader(self.prefix)
        self.assertFalse(reader.poll(now=1)['moving_grade']['fresh'])
        state['sequence']+=1
        Path(self.prefix+'-state-0.json').write_text(json.dumps(state))
        self.assertTrue(reader.poll(now=2)['moving_grade']['fresh'])
        expired=reader.poll(now=2.6)['moving_grade']
        self.assertFalse(expired['fresh'])
        self.assertIsNone(expired['sine_ppm'])

    def test_bad_profile_stops_before_polling(self):
        self.launch(debug=True, AWD_SIM_BAD_PROFILE='1')
        _,stderr=self.process.communicate(timeout=3)
        self.assertEqual(self.process.returncode,22,stderr)
        state=read_slots(self.prefix)
        self.assertEqual(state['stats']['if2_polls'],0)
        self.assertFalse(state['running'])
        self.assertFalse(Path(self.prefix+'-pid').exists())

    def test_m30_restart_stops_receiver_and_pending_stop_is_honored(self):
        self.launch(debug=True, AWD_SIM_RESET_MS='100')
        _,stderr=self.process.communicate(timeout=3)
        self.assertEqual(self.process.returncode,28,stderr)
        self.assertFalse(read_slots(self.prefix)['running'])
        self.assertEqual(read_slots(self.prefix)['stats']['m30_resets'],1)
        Path(self.prefix+'-stop').write_text('stop\n')
        self.launch(debug=True)
        _,stderr=self.process.communicate(timeout=3)
        self.assertEqual(self.process.returncode,0,stderr)
        self.assertEqual(read_slots(self.prefix)['stats']['if2_polls'],0)

    def test_publish_error_cleans_owner_and_path_escape_is_rejected(self):
        Path(self.prefix+'-state-0.json').mkdir()
        self.launch()
        _,stderr=self.process.communicate(timeout=3)
        self.assertEqual(self.process.returncode,24,stderr)
        self.assertFalse(Path(self.prefix+'-pid').exists())
        result=subprocess.run([str(PROGRAM),'--self-test','/tmp/../escaped'],capture_output=True,text=True)
        self.assertEqual(result.returncode,1)
        self.assertIn('temporary shared memory',result.stderr)


if __name__=='__main__':unittest.main(verbosity=2)
