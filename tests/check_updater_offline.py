#!/usr/bin/env python3
"""Exercise the actual update client offline with fake Android metadata and HTTPS.

Usage: python3 tests/check_updater_offline.py /path/to/android-json.jar /path/to/test.apk
Requires JDK 17+ and Android's org.json implementation. No web calls or real install.
"""
import argparse
from pathlib import Path
import os
import subprocess
import tempfile

FIXTURES = {
    "android/content/Context.java": """package android.content;
import java.io.File;
import android.content.pm.PackageManager;
public class Context {
 public final PackageManager pm=new PackageManager(); public final File cache;
 public Context(File cache){this.cache=cache;}
 public File getCacheDir(){return cache;}
 public PackageManager getPackageManager(){return pm;}
 public String getPackageName(){return pm.old.packageName;}
}
""",
    "android/content/pm/PackageManager.java": """package android.content.pm;
public class PackageManager {
 public static final int GET_SIGNING_CERTIFICATES=0x08000000;
 public PackageInfo old,archive;
 public PackageInfo getPackageInfo(String p,int f){return old;}
 public PackageInfo getPackageArchiveInfo(String p,int f){return archive;}
}
""",
    "android/content/pm/PackageInfo.java": """package android.content.pm;
public class PackageInfo {
 public ApplicationInfo applicationInfo=new ApplicationInfo();
 public String packageName,versionName;public SigningInfo signingInfo;public long code;
 public PackageInfo(String p,String v,long n,String signer){packageName=p;versionName=v;code=n;signingInfo=new SigningInfo(signer);}
 public long getLongVersionCode(){return code;}
}
""",
    "android/content/pm/SigningInfo.java": """package android.content.pm;
public class SigningInfo {
 final Signature[] data; public SigningInfo(String key){data=new Signature[]{new Signature(key)};}
 public Signature[] getApkContentsSigners(){return data;}
}
""",
    "android/content/pm/Signature.java": """package android.content.pm;
public class Signature {
 public final String value; public Signature(String v){value=v;}
 @Override public boolean equals(Object o){return o instanceof Signature&&value.equals(((Signature)o).value);}
 @Override public int hashCode(){return value.hashCode();}
}
""",
    "android/content/pm/ApplicationInfo.java": """package android.content.pm;
public class ApplicationInfo {public int minSdkVersion=28;}
""",
    "android/os/Build.java": """package android.os;
public class Build {public static class VERSION { public static int SDK_INT=35; }}
""",
}

def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("android_runtime_jar", type=lambda p: Path(p).resolve(strict=True))
    cli.add_argument("test_apk", type=lambda p: Path(p).resolve(strict=True))
    args = cli.parse_args()
    source = Path(__file__).resolve().parents[1] / "app/src/main/java/ahnu/timetable/AppUpdate.java"
    with tempfile.TemporaryDirectory(prefix="ahnu-offline-update-") as tmp:
        root = Path(tmp)
        files = [str(Path(__file__).resolve().parent / "updater/UpdateOfflineTest.java")]
        for name, content in FIXTURES.items():
            path = root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding="utf-8")
            files.append(str(path))
        classes = root / "classes"
        classes.mkdir()
        subprocess.run(["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-encoding", "UTF-8",
            "-cp", str(args.android_runtime_jar), "-d", str(classes), str(source), *files], check=True)
        subprocess.run(["java", "-cp", os.pathsep.join([str(classes), str(args.android_runtime_jar)]),
            "ahnu.timetable.UpdateOfflineTest", str(args.test_apk)], check=True)

if __name__ == "__main__":
    main()
