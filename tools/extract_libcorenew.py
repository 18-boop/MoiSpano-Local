#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""extract_libcorenew.py — 从你自有的原厂 APK 中提取并修补 libcorenew.so

本仓库**不包含** libcorenew.so。它是 Dermandar / 原厂的私有二进制，
著作权归其权利人，未经许可不得再分发。此脚本面向「自己持有该设备与原版
APK」的使用者，在你的机器上完成提取，不涉及任何下载。

用法：
    python tools/extract_libcorenew.py <原厂.apk> [--out <输出目录>]

默认输出：
    app/src/main/jniLibs/arm64-v8a/libcorenew.so

修补内容（各 3 字节，共 6 字节，文件长度不变）：
    把两处条件分支（b.eq）改成无条件跳转（b），跳过 fram::blend 与
    pano::finishShot 内的调试转储段。原库在 fopen 失败后仍调用
    fprintf/fwrite，会触发 FORTIFY: null FILE* → SIGABRT。
    不修改任何拼接算法逻辑。

校验：
    原版 sha256 = e01451a2674c44b1a4347e4f51cfb03d3ef8334ba68b6695a1c6e5dabacfa2c6
    修补后 sha256 = bef115f6ac5735bf6194f7d66ae8084b33da31da0bdc90ae141949e31e9d8a75
"""
import argparse
import hashlib
import sys
import zipfile
from pathlib import Path

# 原版（未修补）该库的 sha256，用于识别输入是否为目标版本
SHA_ORIG = "e01451a2674c44b1a4347e4f51cfb03d3ef8334ba68b6695a1c6e5dabacfa2c6"
SHA_PATCHED = "bef115f6ac5735bf6194f7d66ae8084b33da31da0bdc90ae141949e31e9d8a75"

# 两处补丁：(文件偏移, 原始 4 字节, 修补后 4 字节)
#   0x34000C89 = b.eq  ->  0x14000064 = b   (fram::blend 调试转储)
#   0x34001228 = b.eq  ->  0x14000091 = b   (pano::finishShot 调试转储)
PATCHES = [
    (0xB70B0, bytes.fromhex("890c0034"), bytes.fromhex("64000014")),
    (0xBC3B0, bytes.fromhex("28120034"), bytes.fromhex("91000014")),
]

LIB_IN_APK = "lib/arm64-v8a/libcorenew.so"


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def main() -> int:
    ap = argparse.ArgumentParser(
        description="从自有原厂 APK 提取并修补 libcorenew.so"
    )
    ap.add_argument("apk", help="原厂 com.deepai.moispano APK 路径")
    ap.add_argument(
        "--out",
        default="app/src/main/jniLibs/arm64-v8a",
        help="输出目录（默认 app/src/main/jniLibs/arm64-v8a）",
    )
    ap.add_argument(
        "--no-patch",
        action="store_true",
        help="只提取不修补（用于比对原始库）",
    )
    args = ap.parse_args()

    apk = Path(args.apk)
    if not apk.is_file():
        print(f"[x] APK 不存在: {apk}", file=sys.stderr)
        return 1

    with zipfile.ZipFile(apk) as z:
        try:
            data = z.read(LIB_IN_APK)
        except KeyError:
            cands = [n for n in z.namelist() if n.endswith("libcorenew.so")]
            print(f"[x] APK 内没有 {LIB_IN_APK}", file=sys.stderr)
            print(f"    找到的候选: {cands or '无'}", file=sys.stderr)
            return 1

    got = sha256(data)
    print(f"[i] 提取: {LIB_IN_APK}  {len(data):,} B")
    print(f"[i] sha256: {got}")

    if got == SHA_PATCHED:
        print("[!] 输入已是修补版，未做改动。")
    elif got != SHA_ORIG:
        print(
            "[!] 输入不是已知的原版库（sha256 不匹配）。\n"
            "    仍会尝试按固定偏移打补丁，但请先确认版本一致。",
            file=sys.stderr,
        )

    buf = bytearray(data)
    if not args.no_patch:
        for off, orig, new in PATCHES:
            cur = bytes(buf[off : off + 4])
            if cur == new:
                print(f"[=] 0x{off:X} 已是补丁状态，跳过")
                continue
            if cur != orig:
                print(
                    f"[x] 0x{off:X} 处字节为 {cur.hex()}，期望 {orig.hex()}；"
                    "版本不匹配，中止。",
                    file=sys.stderr,
                )
                return 2
            buf[off : off + 4] = new
            print(f"[+] 0x{off:X}: {orig.hex()} -> {new.hex()}")

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    out_file = out_dir / "libcorenew.so"
    out_file.write_bytes(bytes(buf))

    final = sha256(bytes(buf))
    print(f"[i] 写出: {out_file}  {len(buf):,} B")
    print(f"[i] sha256: {final}")
    if final == SHA_PATCHED:
        print("[√] 与已验证的补丁版一致")
    else:
        print("[!] 与预期补丁版哈希不一致（若你用了 --no-patch 属正常）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
