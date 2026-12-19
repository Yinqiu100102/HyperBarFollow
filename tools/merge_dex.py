#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""合并 apktool 产物 + 两个 dex -> 最终 APK（未签名）。

用法:
  python tools/merge_dex.py build/base.apk build/hook/classes.dex build/ui/classes2.dex build/merged.apk

说明:
  - base.apk 是 apktool 打出来的（清单/资源/META-INF/xposed），本身不含 dex；
  - classes.dex  = Hook（hook/src 编译，包名 com.hbf.hook）
  - classes2.dex = 界面（ui/src 编译，包名 com.hbf.hyperui）
  - base.apk 里若已有 classes*.dex（例如 apk/ 目录带了 smali），会被跳过并覆盖。
"""
import sys
import zipfile


def main():
    if len(sys.argv) != 5:
        print(__doc__)
        return 1
    base, hook_dex, ui_dex, out = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
    d1 = open(hook_dex, "rb").read()
    d2 = open(ui_dex, "rb").read()
    with zipfile.ZipFile(base) as zb:
        names = zb.namelist()
        with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zo:
            for n in names:
                if n in ("classes.dex", "classes2.dex"):
                    continue
                zo.writestr(n, zb.read(n))
            zo.writestr("classes.dex", d1)
            zo.writestr("classes2.dex", d2)
    print("merged ->", out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
