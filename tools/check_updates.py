from rust_host import setup,SOURCE
native=setup()
#!/usr/bin/env python3
"""Run pure-Java updater checks with small host Android stubs; not a device test.
Requires JDK 17 and org.json:json:20250517 passed as --json-jar.
"""
import argparse, pathlib, subprocess, tempfile, os
p=argparse.ArgumentParser();p.add_argument('--json-jar',required=True);args=p.parse_args()
root=pathlib.Path(__file__).resolve().parents[1];src=root/'app/src/main/java/pk/cinejoy/app';jar=str(pathlib.Path(args.json_jar).resolve())
with tempfile.TemporaryDirectory() as temp:
    sources=[src/n for n in ('SiteBundle.java','AssetRules.java','NavigationPolicy.java','LogSanitizer.java','UpdateFailure.java','UpdateProgress.java')]+list((root/'tests/host').rglob('*.java'))+[root/'tools/AssetRulesChecks.java']
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp',jar,'-d',temp,str(SOURCE),*map(str,sources)],check=True)
    classpath=temp+os.pathsep+jar
    subprocess.run(['java',native,'-cp',classpath,'pk.cinejoy.app.AssetRulesChecks',str(root/'app/src/main/assets/site/upstream-index.html.txt'),str(root/'app/src/main/assets/site/upstream-service-worker.js.txt')],check=True)
    subprocess.run(['java',native,'-cp',classpath,'pk.cinejoy.app.AssetUpdateChecks'],check=True,timeout=30)
