# SPDX-License-Identifier: Apache-2.0
"""Host byte checks only: prove nonvacuous transparent/opaque regions in sealed base."""
from pathlib import Path
import hashlib
import struct
import sys

p=Path(sys.argv[1])
r=(p/'compact.expected.rgba').read_bytes()
t=(p/'compact.edtp').read_bytes()
assert hashlib.sha256(r).hexdigest()=='55b3026fbaf82350f01462848fe14d2cfe796d23a96c4b380c92088ec7b7561b'
assert hashlib.sha256(t).hexdigest()=='caddf4af284c54e7bb874e532fb1ce20c18214bb522a8abb4c38aef4239ed7f1'
assert struct.unpack_from('<6Q10i3fi',t,8)==(
    1,0,1,1,1,1,960,636,0,0,960,636,-10,2,20,15,-150.,-102.,60.,6)
assert len(r)==960*636*4
def pixel(x,y):
    i=(y*960+x)*4
    return r[i:i+4]
regions={'air':(90,94,104,108,0),'solid_under_lamp':(458,428,502,472,255),
         'solid_under_actor':(690,470,730,530,255)}
for name,(l,t,r_,b,a) in regions.items():
    n=sum(1 for y in range(t,b) for x in range(l,r_) if pixel(x,y)[3]==a)
    assert n==(r_-l)*(b-t)
    print(name,n,'exact alpha',a)
assert pixel(480,450).hex()=='735368ff'
assert pixel(462,430).hex()!='0a9cadff'
assert (8<90<104<952 and 8<94<108<628)
print('Pinned origin, clip and occlusion witnesses only; Android layer composition not executed')
