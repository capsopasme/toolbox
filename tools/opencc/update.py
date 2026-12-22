#!/usr/bin/env python3
"""从 OpenCC 官方词库生成应用内的词典和比对用例。

用法：
    npm pack opencc-data@1.4.2 && tar xzf opencc-data-1.4.2.tgz
    pip install opencc==1.4.2
    python3 tools/opencc/update.py package/data 1.4.2 [语料.txt]

- app/src/main/assets/opencc/*.txt：去掉注释、每个词只留首选译法、按 UTF-16 码元排序，
  这样手机上不用再排序，可以直接二分查找。
- app/src/test/resources/opencc_cases.tsv：官方程序对同一批文字给出的结果，单元测试逐字比对。
  （只在给了语料时重新生成）
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/main/assets/opencc"
CASES = ROOT / "app/src/test/resources/opencc_cases.tsv"

FILES = [
    "CJK_Compatibility_Ideographs",
    "STPhrases", "STPhrases_GeneratedFromRegionalPhrases", "STCharacters",
    "TWPhrases", "TWVariantsPhrases", "TWVariants",
    "HKPhrases", "HKVariantsPhrases", "HKVariants",
    "TSPhrases", "TSCharacters",
    "TWPhrasesRev", "TWVariantsRevPhrases", "TWVariantsRev",
    "HKPhrasesRev", "HKVariantsRevPhrases", "HKVariantsRev",
]
CONFIGS = ["s2t", "s2tw", "s2twp", "s2hk", "s2hkp", "t2s", "tw2s", "tw2sp", "hk2s", "hk2sp"]


def convert(src: pathlib.Path) -> str:
    entries = {}
    for line in src.read_text("utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        key, values = line.split("\t")
        entries.setdefault(key, values.split(" ")[0])
    rows = sorted(entries.items(), key=lambda kv: kv[0].encode("utf-16-be"))
    return "".join(f"{k}\t{v}\n" for k, v in rows)


def main() -> None:
    data, version = pathlib.Path(sys.argv[1]), sys.argv[2]
    ASSETS.mkdir(parents=True, exist_ok=True)
    for name in FILES:
        (ASSETS / f"{name}.txt").write_text(convert(data / f"{name}.txt"), "utf-8", newline="\n")
    (ASSETS / "NOTICE").write_text(
        f"OpenCC {version} (https://github.com/BYVoid/OpenCC)\n"
        "Copyright 2010-2026 Carbo Kuo and contributors. Licensed under the Apache License 2.0.\n"
        "Modified: comments removed, only the preferred value of each entry kept, entries re-sorted.\n",
        "utf-8",
    )
    if len(sys.argv) > 3:
        import opencc

        lines = [s for s in pathlib.Path(sys.argv[3]).read_text("utf-8").splitlines() if s.strip()]
        CASES.parent.mkdir(parents=True, exist_ok=True)
        with CASES.open("w", encoding="utf-8", newline="\n") as f:
            for cfg in CONFIGS:
                cc = opencc.OpenCC(cfg, include_tofu_risk_dictionaries=False)
                for s in lines:
                    f.write(f"{cfg}\t{s}\t{cc.convert(s)}\n")


if __name__ == "__main__":
    main()
