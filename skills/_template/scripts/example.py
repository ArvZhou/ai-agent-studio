#!/usr/bin/env python3
"""Minimal script used by the skill template."""

import sys


def main():
    args = sys.argv[1:]
    print("received %d argument(s):" % len(args))
    for index, value in enumerate(args, start=1):
        print("%d: %s" % (index, value))
    return 0


if __name__ == "__main__":
    sys.exit(main())
