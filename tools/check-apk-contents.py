"""Compare a locally signed APK to our build after apksigner has verified its signer."""

import re
import sys
import zipfile


# APK Signature Scheme v2+ is outside the ZIP entries. V1 adds JAR signature files.
SIGNATURE = re.compile(r"META-INF/(?:MANIFEST\.MF|[A-Z0-9_-]{1,8}\.(?:SF|RSA|DSA|EC))", re.ASCII | re.I)


def entries(apk):
    names = apk.namelist()
    if len(names) != len(set(names)):
        raise ValueError("duplicate APK entry")
    return {name for name in names if not SIGNATURE.fullmatch(name)}


def check(unsigned, signed):
    with zipfile.ZipFile(unsigned) as source, zipfile.ZipFile(signed) as candidate:
        files = entries(source)
        if not {"AndroidManifest.xml", "classes.dex", "resources.arsc"} <= files or files != entries(candidate):
            raise ValueError("APK file list changed")
        for name in files:
            if source.getinfo(name).file_size != candidate.getinfo(name).file_size:
                raise ValueError("APK entry size changed")
            with source.open(name) as left, candidate.open(name) as right:
                while chunk := left.read(65536):
                    if chunk != right.read(len(chunk)):
                        raise ValueError("APK entry content changed")
                if right.read(1):
                    raise ValueError("unexpected trailing data")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: check-apk-contents.py unsigned.apk signed.apk")
    check(sys.argv[1], sys.argv[2])
