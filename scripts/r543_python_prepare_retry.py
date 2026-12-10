"""Bounded host-research online preparation retry, never offline or device install."""
import re,time

MIRROR='https://maven-central.storage-download.googleapis.com/maven2/'

def with_ci_mirror(settings,version,kotlin):
    """Modify only a disposable CI project; exact publisher coordinates only."""
    if version not in ('17.0.0','17.2.0'):raise ValueError('Unreviewed Chaquopy version')
    match=re.match(r'\ApluginManagement\s*\{\s*repositories\s*\{',settings)
    if not match or MIRROR in settings:raise ValueError('Unexpected research settings layout')
    coordinates=[('com.chaquo.python','com.chaquo.python.gradle.plugin',version),('com.chaquo.python','gradle',version),
                 ('org.apache.httpcomponents','httpmime','4.5.6')]
    includes='\n'.join('            includeVersion("'+g+'", "'+a+'", "'+v+'")' for g,a,v in coordinates)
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
    marker_missing=(marker in detail and coordinate in detail and "was not found" in lower
                    and "could not resolve plugin artifact" in lower)
    # Retry only the observed exact Maven coordinate / HTTPS endpoint and 429,
    # never arbitrary dependency, checksum, compilation or offline failures.
    url="https://repo.maven.apache.org/maven2/org/apache/httpcomponents/httpmime/4.5.6/httpmime-4.5.6.pom"
    rate_limited=any(url in line and "received status code 429" in line.lower()
                     for line in detail.splitlines()) and "org.apache.httpcomponents:httpmime:4.5.6" in detail
    return marker_missing or rate_limited

def prepare(run,read_log,version,sleep=time.sleep):
    """run(name,refresh) returns the successful attempt result; no hidden failures."""
    for attempt in range(1,4):
        name="prepare" if attempt==1 else "prepare-retry-"+str(attempt)
        try:return run(name,attempt>1),attempt
        except RuntimeError:
            if attempt==3 or not retryable(read_log(name),version):raise
            print("R543_PYTHON_PREPARE_RESOLUTION_RETRY="+str(attempt),flush=True)
            sleep(15*attempt)
