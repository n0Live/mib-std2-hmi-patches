"""Reference consumer of the receiver's two-slot snapshots.

Liveness requires observing the producer's heartbeat advance. On the first read
or after a producer restart, values stay unavailable until the next heartbeat.
Client and J5 monotonic clocks are never subtracted from one another.
"""
import argparse
import copy
import json
import time
from pathlib import Path

CHANNEL_FIELDS = {
    'allrad': ['nominal_command_percent','status_raw'],
    'wheels': ['pulse_counts','quality_raw','direction_raw','speed_kmh'],
    'esp': ['vehicle_speed_kmh','speed_quality_raw','speed_qualifier_raw','abs_braking',
            'asr_request','msr_request','ebv_intervention','eds_intervention','esp_intervention'],
    'parameters': ['teeth_raw','circumference_mm_raw','circumference_quality_raw'],
    'slope': ['grade_percent','quality_raw'],
    'moving_grade': ['sine_ppm'],
    'esp_inertial': ['lateral_g','longitudinal_mps2','yaw_rate_magnitude_deg_s','yaw_sign_raw',
                     'yaw_quality_raw','lateral_quality_raw','longitudinal_quality_raw','standstill_raw'],
}
OPTIONAL_CHANNELS = {'slope', 'esp_inertial', 'moving_grade'}


def read_slots(prefix):
    snapshots=[]
    for slot in (0,1):
        try:
            with Path(f'{prefix}-state-{slot}.json').open('rb') as file:
                data=file.read(16385)
            if len(data)>16384:
                continue
            value=json.loads(data)
            if value.get('schema')!=1 or type(value.get('running')) is not bool:
                continue
            for field in ('started_monotonic_ms','published_monotonic_ms','sequence','pid'):
                if type(value.get(field)) is not int or value[field]<0:
                    raise ValueError('Invalid producer metadata')
            if any(not isinstance(value.get(ch),dict) for ch in CHANNEL_FIELDS if ch not in OPTIONAL_CHANNELS or ch in value):
                continue
            for ch in CHANNEL_FIELDS:
                if ch not in value:
                    continue
                state=value[ch]
                if type(state.get('fresh')) is not bool or type(state.get('ttl_ms')) is not int or not 0<=state['ttl_ms']<=60000:
                    raise ValueError('Invalid freshness metadata')
                age=state.get('age_ms')
                if age is not None and (type(age) is not int or age<0):
                    raise ValueError('Invalid channel age')
            snapshots.append(value)
        except (OSError,ValueError,TypeError,AttributeError):
            continue
    return max(snapshots,key=lambda v:(v['started_monotonic_ms'],v['published_monotonic_ms'],v['sequence'])) if snapshots else None


class SnapshotReader:
    def __init__(self,prefix,heartbeat_timeout_ms=2000):
        self.prefix=prefix
        self.timeout=heartbeat_timeout_ms
        self.value=None
        self.last_change=None
        self.confirmed=False

    def poll(self,now=None):
        now=time.monotonic() if now is None else now
        incoming=read_slots(self.prefix)
        if incoming is not None:
            instance=(incoming['started_monotonic_ms'],incoming['pid'])
            order=(incoming['published_monotonic_ms'],incoming['sequence'])
            old_instance=(self.value['started_monotonic_ms'],self.value['pid']) if self.value else None
            old_order=(self.value['published_monotonic_ms'],self.value['sequence']) if self.value else None
            if self.value is None or instance[0]>old_instance[0]:
                self.value=incoming;self.last_change=now;self.confirmed=False
            elif instance==old_instance and order>old_order:
                self.value=incoming;self.last_change=now;self.confirmed=True
            elif instance!=old_instance and instance[0]==old_instance[0] and order>old_order:
                self.value=incoming;self.last_change=now;self.confirmed=False
        if self.value is None:
            return None
        result=copy.deepcopy(self.value)
        elapsed=max(0,int((now-self.last_change)*1000))
        alive=self.confirmed and elapsed<=self.timeout and result['running']
        result['receiver_alive']=alive
        result['heartbeat_age_ms']=elapsed
        for channel,fields in CHANNEL_FIELDS.items():
            if channel not in result:
                continue
            state=result[channel]
            age=state.get('age_ms')
            if type(age) is int and age>=0:
                age+=elapsed;state['age_ms']=age
            else:
                age=None
            fresh=alive and state.get('fresh') is True and age is not None and age<=state.get('ttl_ms',0)
            state['fresh']=fresh
            if not fresh:
                for field in fields:
                    state[field]=[None]*4 if channel=='wheels' else None
        if (not result['parameters']['fresh']
                and result['wheels'].get('speed_state', 'estimated_from_esp10') == 'estimated_from_esp10'):
            result['wheels']['speed_kmh']=[None]*4
        return result


def main():
    parser=argparse.ArgumentParser(__doc__)
    parser.add_argument('prefix',type=Path)
    parser.add_argument('--watch',action='store_true')
    args=parser.parse_args()
    reader=SnapshotReader(args.prefix)
    while True:
        print(json.dumps(reader.poll()),flush=True)
        if not args.watch:
            break
        time.sleep(0.1)


if __name__=='__main__':
    main()
