"""Shared setup for standalone Java regression programs that now execute the Rust core."""
import pathlib,platform,subprocess
ROOT=pathlib.Path(__file__).resolve().parents[1]
def setup():
    subprocess.run(['python' if platform.system()=='Windows' else 'python3',str(ROOT/'tools/build_rust.py'),'--host'],check=True)
    filename={'Windows':'cinejoy_core.dll','Darwin':'libcinejoy_core.dylib','Linux':'libcinejoy_core.so'}[platform.system()]
    return '-Dcinejoy.rust.library='+str(ROOT/'native/target/release'/filename)
SOURCE=ROOT/'app/src/main/java/pk/cinejoy/app/RustCore.java'
