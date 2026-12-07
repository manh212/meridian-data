import hashlib
import io
import sys
import urllib.request
import wave

import numpy as np
import onnxruntime as ort

session = ort.InferenceSession(sys.argv[1], providers=["CPUExecutionProvider"])
assert {item.name for item in session.get_inputs()} == {"input", "state", "sr"}


def probabilities(audio):
    state = np.zeros((2, 1, 128), dtype=np.float32)
    context = np.zeros(64, dtype=np.float32)
    values = []
    for start in range(0, len(audio) - 511, 512):
        frame = audio[start:start + 512]
        output, state = session.run(None, {"input": np.concatenate((context, frame))[None, :],
                                          "state": state, "sr": np.array(16000, dtype=np.int64)})
        assert state.shape == (2, 1, 128)
        value = float(output[0][0])
        assert np.isfinite(value) and 0 <= value <= 1
        values.append(value)
        context = frame[-64:]
    return np.array(values)


assert probabilities(np.zeros(16000, dtype=np.float32)).max() < 0.2
url = "https://raw.githubusercontent.com/snakers4/silero-vad/446da2ad95fc90d67a3b12e12ea3f5410b9b3ec4/tests/data/test.wav"
with urllib.request.urlopen(url, timeout=90) as response:
    fixture = response.read()
assert hashlib.sha256(fixture).hexdigest() == "89f17d9c94c4b31eb320f424628bcbc920abaddbee6e2760fd868bfb1d9a2e47"
with wave.open(io.BytesIO(fixture)) as wav:
    assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (16000, 1, 2)
    speech = np.frombuffer(wav.readframes(wav.getnframes()), dtype="<i2").astype(np.float32) / 32768
values = probabilities(np.concatenate((speech, np.zeros(32000, dtype=np.float32))))
assert (values > 0.65).sum() > 30
assert values[-20:].max() < 0.35
print("Silero VAD: model contract, silence, speech fixture and trailing silence passed")
