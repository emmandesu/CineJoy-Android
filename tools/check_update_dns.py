from rust_host import setup,SOURCE
native=setup()
#!/usr/bin/env python3
"""Host tests for production UpdateDns and AssetHttp after Gradle resolves their dependencies."""
import argparse,pathlib,subprocess,tempfile,os
p=argparse.ArgumentParser();p.add_argument('--gradle-cache',default=str(pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1'));a=p.parse_args()
cache=pathlib.Path(a.gradle_cache);root=pathlib.Path(__file__).resolve().parents[1];src=root/'app/src/main/java/pk/cinejoy/app'
def jar(group,artifact,version):return str(next((cache/group/artifact/version).rglob('*.jar')))
libs=[jar('com.squareup.okhttp3',x,'4.12.0') for x in ('okhttp',)]+[jar('com.squareup.okio','okio-jvm','3.6.0'),jar('org.jetbrains.kotlin','kotlin-stdlib','1.9.10')]
with tempfile.TemporaryDirectory() as temp:
    cp=os.pathsep.join(libs)
    sources=[src/n for n in ('UpdateDns.java','AssetHttp.java','AssetRules.java','LogSanitizer.java','UpdateFailure.java','UpdateProgress.java','BoundedLookup.java','AppDnsResolver.java')]+[root/'tests/host/pk/cinejoy/app/DebugLog.java',root/'tools/UpdateDnsChecks.java',root/'tools/UpdateProgressChecks.java']
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp',cp,'-d',temp,str(SOURCE),*map(str,sources)],check=True)
    subprocess.run(['java',native,'-cp',temp+os.pathsep+cp,'pk.cinejoy.app.UpdateDnsChecks'],check=True,timeout=30)
    subprocess.run(['java',native,'-cp',temp+os.pathsep+cp,'pk.cinejoy.app.UpdateProgressChecks'],check=True,timeout=30)
