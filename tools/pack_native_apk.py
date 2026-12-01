import sys
import zipfile

# Pack a native Android APK: take the aapt2-linked base, add classes.dex and
# the Stockfish binary for one ABI, keep everything else as-is.
# usage: pack_native_apk.py base.apk classes.dex out.apk abi so_path

base, dex, out, abi, so_path = sys.argv[1:6]

with zipfile.ZipFile(base) as zin:
    items = zin.infolist()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in items:
            data = zin.read(item.filename)
            zout.writestr(item, data)
        zout.write(dex, "classes.dex")
        zout.write(so_path, "lib/%s/libstockfish.so" % abi)

print("packed", out)
