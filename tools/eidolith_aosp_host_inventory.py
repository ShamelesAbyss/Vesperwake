# SPDX-License-Identifier: Apache-2.0
"""Read-only inspection of an exact official AOSP build host archive."""
import hashlib,json,os,sys,posixpath,re,resource,stat,subprocess,tarfile
from pathlib import Path

SIZE=934332700
WANT=set("bin/adb bin/cvd bin/crosvm bin/launch_cvd bin/stop_cvd bin/assemble_cvd bin/run_cvd".split())
def need(ok,msg):
    if not ok: raise ValueError(msg)
def safe(p):
    p=p.removeprefix("./").rstrip("/")
    need(re.fullmatch("[ -~]{1,768}",p) and chr(92) not in p and
         all(w not in ("",".","..") for w in p.split("/")),"unsafe tar path")
    return p
def info(buf):
    result={"sha256":hashlib.sha256(buf).hexdigest(),"format":"non-ELF","needed":[]}
    if not buf.startswith(bytes.fromhex("7f454c46")):return result
    need(len(buf)>=64 and buf[4:6]==bytes((2,1)) and buf[18:20]==bytes((62,0)),"unexpected ELF architecture")
    fd=os.memfd_create("eidolith-cvd-inspect",os.MFD_CLOEXEC)
    try:
        with os.fdopen(os.dup(fd),"wb") as f:f.write(buf)
        proc=subprocess.run(["/usr/bin/readelf","-lWd",f"/proc/self/fd/{fd}"],pass_fds=(fd,),
              capture_output=True,check=True,timeout=8,env={"LC_ALL":"C"})
        need(len(proc.stdout)<1024**2,"oversized readelf report")
        out=proc.stdout.decode("ascii")
        dep=re.findall(r"Shared library: \[([\w.+-]+)\]",out)
        need(len(dep)==out.count("(NEEDED)"),"unrecognized ELF dependency string")
        return {**result,"format":"ELF x86-64","needed":sorted(set(dep)),
                "interp":re.findall(r"program interpreter: ([^\]]+)",out)}
    finally:os.close(fd)
def audit(p,size=SIZE):
    st=p.lstat()
    need(p.resolve(strict=True)==p and stat.S_ISREG(st.st_mode) and st.st_size==size,"archive identity or size")
    with os.fdopen(os.open(p,os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW),"rb") as raw:
        before=os.fstat(raw.fileno());need((before.st_dev,before.st_ino)==(st.st_dev,st.st_ino),"archive inode changed")
        digest=hashlib.file_digest(raw,"sha256").hexdigest();raw.seek(0)
        inv={}; links={}; libs=set(); found={}; notices=[]; total=0
        with tarfile.open(fileobj=raw,mode="r|gz") as tar:
            for m in tar:
                if m.name in ("./",".","") and m.isdir():continue
                n=safe(m.name)
                need(n not in inv and len(inv)<100000 and 0<=m.size<=2*1024**3 and
                     not m.issparse() and not m.mode&0o7000 and
                     (m.isdir() or m.isfile() or m.issym() or m.islnk()),"unsafe/bounded member")
                inv[n]=("d" if m.isdir() else "f" if m.isfile() else "l",m.size,m.mode)
                total+=m.size;need(total<=8*1024**3,"expanded archive too large")
                if m.issym() or m.islnk():
                    need(not m.linkname.startswith("/") and chr(92) not in m.linkname,"absolute archive target")
                    links[n]=safe(posixpath.normpath(m.linkname if m.islnk() else posixpath.join(posixpath.dirname(n),m.linkname)))
                name=posixpath.basename(n)
                if not m.isdir() and re.fullmatch(r"[^/]+\.so(?:\.[\w]+)*",name):libs.add(name)
                if re.fullmatch(r"(?:NOTICE|LICENSE|COPYING)(?:\..*)?",name):notices.append(n)
                if n in WANT and m.isfile():
                    need(0<m.size<=128*1024**2 and m.mode&0o100,"requested executable unsafe")
                    buf=tar.extractfile(m).read(m.size+1)
                    need(len(buf)==m.size,"truncated executable");found[n]=info(buf)
        for n in inv:
            parts=n.split("/")
            need(all(inv.get("/".join(parts[:i]),("d",0,0))[0]=="d" for i in range(1,len(parts))),"non-directory parent")
        targets={}
        for k in sorted(WANT&inv.keys()):
            cur=k;visited=set()
            while cur in links:
                need(cur not in visited and len(visited)<12,"unsafe link cycle")
                visited.add(cur);cur=links[cur]
            need(cur in inv and inv[cur][0]=="f","unresolved required member")
            targets[k]=cur
        remaining=set(targets.values())-found.keys()
        if remaining:
            raw.seek(0)
            with tarfile.open(fileobj=raw,mode="r|gz") as tar:
                for m in tar:
                    n=m.name.removeprefix("./").rstrip("/")
                    if n not in remaining: continue
                    need(m.isfile() and inv[n]==("f",m.size,m.mode) and
                         0<m.size<=128*1024**2 and m.mode&0o100,"resolved executable unsafe")
                    b=tar.extractfile(m).read(m.size+1);need(len(b)==m.size,"resolved executable truncated")
                    found[n]=info(b);remaining.remove(n)
                    if not remaining:break
        need(not remaining,"missing resolved member")
        end=os.fstat(raw.fileno());need((end.st_size,end.st_ctime_ns,end.st_mtime_ns)==
                    (before.st_size,before.st_ctime_ns,before.st_mtime_ns),"archive changed")
    bins={k:{**found[v],"path":v} for k,v in targets.items()}
    ld=subprocess.run(["/sbin/ldconfig","-p"],capture_output=True,check=True,timeout=5)
    need(len(ld.stdout)<=4*1024**2,"host library cache too large")
    host={n.decode("ascii") for n in re.findall(rb"^\s*([^\s]+)\s+\([^)]*x86-64[^)]*\)\s+=>",ld.stdout,re.M)}
    missing={n for b in bins.values() for n in b["needed"]}-libs-host
    return {"build":"17174557","observed_sha256":digest,"vendor_sha256":None,"archive_bytes":size,
            "member_count":len(inv),"expanded_bytes":total,"bins":bins,"missing_tools":sorted(WANT-bins.keys()),
            "direct_dependency_names_not_seen":sorted(missing),"license_entries":sorted(notices)[:24],
            "dependency_resolution_verified":False,"guest_booted":False,"archive_extracted":False,
            "candidate_binary_executed":False}
if __name__=="__main__":
    resource.setrlimit(resource.RLIMIT_AS,(1024**3,1024**3))
    try:print("EIDOLITH_AOSP_HOST_ARCHIVE "+json.dumps(audit(Path(sys.argv[1])),sort_keys=True))
    except (OSError,ValueError,subprocess.SubprocessError,tarfile.TarError) as e:
        sys.exit("EIDOLITH_AOSP_HOST_ARCHIVE_NONPASS "+str(e))
