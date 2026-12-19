"""Compatibility entry point for the shared JavaScript draw sound renderer."""
from pathlib import Path
import subprocess
import sys


if __name__ == "__main__":
    script = Path(__file__).with_suffix(".mjs")
    try:
        sys.exit(subprocess.call(["node", str(script), *sys.argv[1:]]))
    except FileNotFoundError:
        sys.exit("请安装 Node.js 22.7 或更新版本，再生成抽卡音效。")
