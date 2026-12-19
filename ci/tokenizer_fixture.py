from hashlib import sha256
import json
from pathlib import Path
import re
import subprocess
import sys

import sentencepiece


directory = Path(sys.argv[1]).resolve()
directory.mkdir(parents=True, exist_ok=True)
source = next(Path("keyboard-modules/vietnamese/src/main").rglob("VietnameseSpellModels.kt"))
catalog = source.read_text(encoding="utf-8")
revision = re.search(r'const val REVISION = "([0-9a-f]{40})"', catalog)[1]
files = dict(re.findall(r'Spec\("([^"]+)", [\d_]+, "([0-9a-f]{64})"\)', catalog))
for name in ("sentencepiece.bpe.model", "dict.txt"):
    url = f"https://huggingface.co/nrl-ai/vn-spell-correction-small-onnx-int8/resolve/{revision}/{name}"
    target = directory / name
    subprocess.run(["curl", "-fsSL", "--retry", "3", "--max-time", "75",
                    url, "-o", str(target)], check=True)
    if sha256(target.read_bytes()).hexdigest() != files[name]:
        raise ValueError(f"Unexpected digest for {name}")

processor = sentencepiece.SentencePieceProcessor(model_file=str(directory / "sentencepiece.bpe.model"))
vocabulary = {"<s>": 0, "<pad>": 1, "</s>": 2, "<unk>": 3}
for line in (directory / "dict.txt").read_text(encoding="utf-8").splitlines():
    vocabulary[line.split()[0]] = len(vocabulary)
tokens = {value: key for key, value in vocabulary.items()}
cases = []
for text in ("Tôi yêu Việt Nam.", "Xin chào!", "  hai   từ ", "A\nB", "🙂", "123.000 đồng", ""):
    ids = [0] + [vocabulary.get(piece, 3) for piece in processor.encode(text, out_type=str)] + [2]
    decoded = "".join(tokens[token] for token in ids if token > 3).replace("▁", " ").strip()
    cases.append({"text": text, "ids": ids, "decoded": decoded})
fixture = {"directory": str(directory), "cases": cases}
(directory / "fixture.json").write_text(json.dumps(fixture), encoding="utf-8")
