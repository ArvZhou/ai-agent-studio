#!/usr/bin/env python3
"""Count characters, words, lines and CJK characters."""

import re
import sys


def stats(text):
    cjk = len(re.findall(r"[一-鿿㐀-䶿]", text))
    words = len(re.findall(r"\S+", text))
    lines = 0 if text == "" else text.count("\n") + 1
    return {
        "chars": len(text),
        "chars_no_space": len(re.sub(r"\s", "", text)),
        "words": words,
        "lines": lines,
        "cjk_chars": cjk,
    }


def main():
    text = " ".join(sys.argv[1:]) if len(sys.argv) > 1 else sys.stdin.read()
    if not text:
        print("no input text", file=sys.stderr)
        return 2
    result = stats(text)
    for key, value in result.items():
        print(f"{key}: {value}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
