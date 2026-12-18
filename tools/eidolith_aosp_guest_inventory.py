# SPDX-License-Identifier: Apache-2.0
"""Read only the central directory of the exact immutable AOSP guest ZIP."""
import io
import json
import re
import stat
import zipfile
from eidolith_aosp_resolve_artifact import BRANCH,BUILD,TARGET,FILES,OBJECTS,NoRedirect,build_opener,descriptor,need,response

NAME="aosp_cf_x86_64_only_phone-img-17174557.zip"
CAP=256*1024
class RemoteDirectory(io.RawIOBase):
    def __init__(self,opener,url,n,generation):
        super().__init__()
        self.opener,self.url,self.n,self.generation=opener,url,n,generation
        self.cur=self.downloads=self.bytes=0
    def seekable(self):return True
    def tell(self):return self.cur
    def seek(self,off,whence=0):
        need(whence in (0,1,2),"unexpected seek mode")
        cur=(0,self.cur,self.n)[whence]+off
        need(0<=cur<=self.n,"seek outside object")
        self.cur=cur
        return cur
    def read(self,n=-1):
        if n<0:n=self.n-self.cur
        n=min(n,self.n-self.cur)
        if n==0:return b""
        lo=self.cur;hi=lo+n-1
        need(n<=CAP and self.bytes+n<=CAP and self.downloads<12,"central directory read budget")
        with response(self.opener,self.url,headers={"Accept-Encoding":"identity","Range":f"bytes={lo}-{hi}"}) as h:
            need(h.status==206 and h.geturl()==self.url and h.headers.get("x-goog-generation")==self.generation and
                 h.headers.get("Content-Range")==f"bytes {lo}-{hi}/{self.n}","nonexact GCS range/identity")
            data=h.read(n+1);need(len(data)==n,"range response size")
        self.cur+=n;self.bytes+=n;self.downloads+=1
        return data
def main():
    o=build_opener(NoRedirect)
    viewer=f"https://ci.android.com/builds/submitted/{BUILD}/{TARGET}/latest/{NAME}"
    with response(o,viewer,headers={"Accept":"text/html","Accept-Encoding":"identity"}) as h:
        need(h.status==200 and h.geturl()==viewer and h.headers.get_content_type()=="text/html","wrong viewer response")
        html=h.read(262145);need(0<len(html)<=262144,"unexpected viewer size")
    url,_=descriptor(html,NAME)
    length=FILES[NAME];generation,md5,crc=OBJECTS[NAME]
    with response(o,url,"HEAD") as h:
        hsh=dict(w.strip().split("=",1) for field in h.headers.get_all("x-goog-hash",[]) for w in field.split(",") if "=" in w)
        need(h.status==200 and h.geturl()==url and h.headers.get("Content-Length")==str(length) and
             (h.headers.get("x-goog-generation"),hsh.get("md5"),hsh.get("crc32c"))==(generation,md5,crc),"wrong exact object")
    rr=RemoteDirectory(o,url,length,generation)
    members={}
    with zipfile.ZipFile(rr) as z:
        need(0<len(z.infolist())<=256,"guest member count")
        for i in z.infolist():
            mode=(i.external_attr>>16)&0xFFFF
            need(re.fullmatch(r"[A-Za-z0-9_.-]{1,180}",i.filename) and i.filename not in (".","..")
                and i.filename not in members and not i.is_dir() and not i.flag_bits&1
                and not stat.S_ISLNK(mode) and 0<=i.file_size<=8*1024**3,"guest member type or name")
            members[i.filename]={"stored_bytes":i.compress_size,"expanded_bytes":i.file_size,"crc32":f"{i.CRC:08x}"}
    print(json.dumps({"build":BUILD,"zip_bytes":length,"expanded_bytes":sum(x["expanded_bytes"] for x in members.values()),
        "range_bytes_read":rr.bytes,"range_requests":rr.downloads,"members":members,
        "filesystem_extracted":False,"guest_booted":False,"body_sha256_verified":False},sort_keys=True))
if __name__=="__main__":main()
