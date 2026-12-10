"""Bounded host-research online preparation retry, never offline or device install."""
import re,time

MIRROR='https://maven-central.storage-download.googleapis.com/maven2/'

def with_ci_mirror(settings,version,kotlin):
    """Modify only a disposable CI project; exact publisher coordinates only."""
    if version not in ('17.0.0','17.2.0'):raise ValueError('Unreviewed Chaquopy version')
    match=re.match(r'\ApluginManagement\s*\{\s*repositories\s*\{',settings)
    if not match or MIRROR in settings:raise ValueError('Unexpected research settings layout')
    coordinates=[('com.chaquo.python','com.chaquo.python.gradle.plugin'),('com.chaquo.python','gradle')]
    includes='\n'.join('            includeVersion("'+g+'", "'+a+'", "'+version+'")' for g,a in coordinates)
    url='url = uri("'+MIRROR+'")' if kotlin else 'url = uri("'+MIRROR+'")'
    block='\n        maven {\n            name = "r543ChaquopyCiMirror"\n            '+url+'\n            content {\n'+includes+'\n            }\n        }\n        '
    return settings[:match.end()]+block+settings[match.end():]

def retryable(detail,version):
    if version not in ("17.0.0","17.2.0"):return False
    lower=detail.lower()
    denied=("checksum mismatch","hash mismatch","signature invalid","verification failed",
            "dependency verification","pkix","sslhandshakeexception","certificate",
            "401 unauthorized","403 forbidden","404 not found","compilation error",
            "there were failing tests","execution failed for task")
    if any(x in lower for x in denied):return False
    marker="Plugin [id: 'com.chaquo.python', version: '"+version+"'"
    coordinate="com.chaquo.python:com.chaquo.python.gradle.plugin:"+version
    return (marker in detail and coordinate in detail and "was not found" in lower
            and "could not resolve plugin artifact" in lower)

def prepare(run,read_log,version,sleep=time.sleep):
    """run(name,refresh) returns the successful attempt result; no hidden failures."""
    for attempt in range(1,4):
        name="prepare" if attempt==1 else "prepare-retry-"+str(attempt)
        try:return run(name,attempt>1),attempt
        except RuntimeError:
            if attempt==3 or not retryable(read_log(name),version):raise
            print("R543_CHAQUOPY_MARKER_RESOLUTION_RETRY="+str(attempt),flush=True)
            sleep(15*attempt)
