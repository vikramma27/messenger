"""Natural Tamil voices say the short answers, each several times: other pace, louder, softer, with noise."""
import sys, numpy as np, torch
from transformers import VitsModel, AutoTokenizer
from scipy.signal import resample_poly
name = 'facebook/mms-tts-tam'; m = VitsModel.from_pretrained(name); t = AutoTokenizer.from_pretrained(name)
for i, line in enumerate(open(sys.argv[1], encoding='utf-8').read().split('\n')):
    if not line.strip(): continue
    print(f'ta-{i + 10} = {line}')
    for k, (pace, noise) in enumerate([(1.0, 0), (0.85, 0), (1.0, 0.01), (0.75, 0.003)]):
        torch.manual_seed(k); m.speaking_rate = pace
        with torch.no_grad(): w = m(**t(line, return_tensors='pt')).waveform[0].numpy()
        w = w / max(1e-6, abs(w).max()) * 0.6; w = np.concatenate([np.zeros(8000), w, np.zeros(16000)]); w += np.random.default_rng(k).normal(0, 1, len(w)) * noise
        w.astype('float32').tofile(f'ta-{i + 10}-{k}.f32')
