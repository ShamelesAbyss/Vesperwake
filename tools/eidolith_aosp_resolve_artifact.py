# SPDX-License-Identifier: Apache-2.0
"""Resolve Google's public CI viewer descriptor to its immutable GCS object."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import sys
import time
from urllib.parse import parse_qs,urlsplit
from urllib.request import build_opener,HTTPRedirectHandler,Request

BUILD="17174557"
TARGET="aosp_cf_x86_64_only_phone-userdebug"
BRANCH="aosp-android-latest-release"
FILES={"cvd-host_package.tar.gz":934332700,"aosp_cf_x86_64_only_phone-img-17174557.zip":1382687685}
OBJECT_ID="cccf5841af71dafe240031ac55383f4dd6858c8f10b4ed38f713d5d28fcdbbd5"
OBJECTS={"cvd-host_package.tar.gz":("1796851465730999","YqChJRw9fUXna1NLBeMs2A==","s5xl8Q=="),
         "aosp_cf_x86_64_only_phone-img-17174557.zip":("1796851484848564","5R0EmjgxpKrz3/URf7DPJw==","nL/inQ==")}

def need(ok,msg):
    if not ok:raise ValueError(msg)
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):
        return None
class SilentError(Exception):
    pass
def unique(pairs):
    result={}
    for k,v in pairs:
        need(k not in result,"duplicate descriptor field")
        result[k]=v
    return result
def descriptor(data,name):
    mat=re.search(rb"\bvar\s+JSVariables\s*=\s*",data)
    need(mat is not None,"CI viewer descriptor absent")
    d,end=json.JSONDecoder(object_pairs_hook=unique).raw_decode(data[mat.end():].decode("utf-8"))
    need(type(d) is dict and d.get("artifact")==name and d.get("artifactSource")=="build"
         and d.get("buildId")==BUILD and d.get("branch")==BRANCH and d.get("target")==TARGET
         and d.get("forceLogin") is False and d.get("idToken") is None,"unexpected viewer scope")
    u=urlsplit(d["artifactUrl"])
    path=re.escape(f"/android-build/builds/{BRANCH}-linux-{TARGET}/{BUILD}/")+r"([a-f0-9]{64})/1/"+re.escape(name)
    match=re.fullmatch(path,u.path)
    need(u.scheme=="https" and u.netloc=="storage.googleapis.com" and not u.fragment and match is not None and match[1]==OBJECT_ID,
         "unexpected object host or identity")
    query=parse_qs(u.query,strict_parsing=True,max_num_fields=3)
    need(set(query)=={"GoogleAccessId","Expires","Signature"} and all(len(v)==1 for v in query.values()),
         "unexpected signed public descriptor")
    need(query["GoogleAccessId"]==["gcs-sign@android-builds-project.google.com.iam.gserviceaccount.com"]
         and bool(re.fullmatch(r"[0-9]{10}",query["Expires"][0]))
         and 0<int(query["Expires"][0])-int(time.time())<86400,"invalid object signer/expiry")
    need(re.fullmatch("[A-Za-z0-9+/=]{32,2048}",query["Signature"][0]) is not None,"invalid descriptor signature alphabet")
    return d["artifactUrl"],match[1]
def response(opener,url,method="GET",headers=None,secs=20):
    try:
        return opener.open(Request(url,method=method,headers=headers or {"Accept-Encoding":"identity"}),timeout=secs)
    except Exception as e:
        raise SilentError(f"{method} {type(e).__name__}, status={getattr(e,'code','unavailable')}") from None
def run(name,out,prefix=False):
    opener=build_opener(NoRedirect)
    viewer=f"https://ci.android.com/builds/submitted/{BUILD}/{TARGET}/latest/{name}"
    with response(opener,viewer,headers={"Accept":"text/html","Accept-Encoding":"identity"}) as h:
        need(h.status==200 and h.geturl()==viewer and h.headers.get_content_type()=="text/html","unexpected CI response")
        payload=h.read(262145);need(0<len(payload)<=262144,"unexpected viewer size")
    url,object_id=descriptor(payload,name)
    with response(opener,url,"HEAD") as h:
        length=h.headers.get("Content-Length","")
        need(h.status==200 and h.geturl()==url and length==str(FILES[name]),"GCS artifact length or route differs")
        vals=h.headers.get_all("x-goog-hash",[])
        hashes=dict(w.strip().split("=",1) for field in vals for w in field.split(",") if "=" in w)
        need(set(hashes)<={"md5","crc32c"},"unexpected artifact integrity metadata")
        generation=h.headers.get("x-goog-generation","")
        need((generation,hashes.get("md5"),hashes.get("crc32c"))==OBJECTS[name],
             "unexpected object generation or checksum metadata")
    props={"build":BUILD,"name":name,"object_id":object_id,"bytes":int(length),"generation":generation,
           "md5_b64":hashes.get("md5"),"crc32c_b64":hashes.get("crc32c"),"vendor_sha256":None}
    if prefix:
        headers={"Accept-Encoding":"identity","Range":"bytes=0-15"}
        with response(opener,url,headers=headers) as h:
            need(h.status==206 and h.headers.get("Content-Range")==f"bytes 0-15/{length}","bounded GCS range unsupported")
            data=h.read(17);expected=bytes.fromhex("1f8b" if name.endswith(".gz") else "504b0304")
            need(len(data)==16 and data.startswith(expected),"unexpected archive prefix")
        props["archive_prefix_verified"]=True
    if out:
        with response(opener,url,secs=45) as h:
            need(h.status==200 and h.geturl()==url and h.headers.get("Content-Length")==length and
                 h.headers.get("x-goog-generation")==generation,"GCS object changed before download")
            sha=hashlib.sha256();md5=hashlib.md5(usedforsecurity=False);count=0;start=time.monotonic()
            with out.open("xb") as dst:
                try:
                    while chunk:=h.read(2*1024*1024):
                        count+=len(chunk)
                        need(count<=int(length) and time.monotonic()-start<360,"download bounds")
                        sha.update(chunk);md5.update(chunk);dst.write(chunk)
                    need(count==int(length),"incomplete host payload")
                    need(base64.b64encode(md5.digest()).decode()==hashes["md5"],"GCS MD5 transport mismatch")
                except Exception:
                    dst.close();out.unlink(missing_ok=True);raise
        props["observed_sha256"]=sha.hexdigest()
    print("EIDOLITH_AOSP_OBJECT "+json.dumps(props,sort_keys=True))

if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("name",choices=FILES);p.add_argument("--output",type=Path);p.add_argument("--prefix",action="store_true");args=p.parse_args()
    os.umask(0o077)
    try:run(args.name,args.output,args.prefix)
    except (ValueError,SilentError,TypeError,KeyError,OSError) as e:sys.exit("EIDOLITH_AOSP_OBJECT_NONPASS "+str(e).split("?")[0])
