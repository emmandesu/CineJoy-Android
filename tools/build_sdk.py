#!/usr/bin/env python3
"""Compatibility entry point: the AndroidX bridge now requires a normal Gradle build."""
import os,pathlib,subprocess
root=pathlib.Path(__file__).resolve().parents[1]
wrapper=root/('gradlew.bat' if os.name=='nt' else 'gradlew')
subprocess.run([str(wrapper),':app:assembleRelease',':app:lintRelease'],cwd=root,check=True)
print(root/'app/build/outputs/apk/release/app-release.apk')
