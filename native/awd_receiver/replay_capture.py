"""Replay an existing paired capture through the compiled native core on host.
Time inside the test program is synthetic and never used as vehicle timing.
"""
import gzip
import json
import subprocess
import sys
from pathlib import Path

root=Path(__file__).resolve().parents[2]
data=gzip.decompress(Path(sys.argv[1]).read_bytes())
result=subprocess.run([str(root/'.cache/awd-receiver/test_receiver'),'--replay'],
                      input=data,capture_output=True,check=True,timeout=30)
stats=json.loads(result.stdout)
assert stats['rows']==600000 and stats['accepted']==105 and stats['slope']==12,stats
print(json.dumps(stats))
print('Real capture replay through compiled native core: PASS')
