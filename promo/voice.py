"""Speaks the lines of the films on GitHub's free machine: python voice.py OUT [NAME ...]. lines/NAME.json -> OUT/NAME/ID.wav (24 kHz) and
voices/NAME.json with the time of every word, from which the films take their pace. The voice is Kokoro-82M (Apache 2.0), an open model that
runs on the processor of that machine; no service is asked."""
import json, pathlib, re, sys
import numpy as np, soundfile as sf
from kokoro import KPipeline

here = pathlib.Path(__file__).parent; out = pathlib.Path(sys.argv[1]); names = sys.argv[2:] or sorted(p.stem for p in (here / 'lines').glob('*.json')); pipes = {}
for name in names:
    times = {}; (out / name).mkdir(parents=True, exist_ok=True)
    for l in json.loads((here / 'lines' / f'{name}.json').read_text('utf-8')):
        pipe = pipes.setdefault(l['voice'][0], None) or pipes.__setitem__(l['voice'][0], KPipeline(lang_code=l['voice'][0], repo_id='hexgrad/Kokoro-82M')) or pipes[l['voice'][0]]
        sound, words, at = [], [], 0.0
        for r in pipe(l['say'], voice=l['voice'], speed=l.get('speed', 1)):
            for k in r.tokens or []:
                if k.start_ts is None or k.end_ts is None or not re.search(r'\w', k.text):
                    if words and k.text.strip(): words[-1]['w'] += k.text.strip()
                    continue
                words.append({'w': k.text, 'a': round(at + k.start_ts, 3), 'b': round(at + k.end_ts, 3), 'open': not k.whitespace})
            a = r.audio.numpy(); sound.append(a); at += len(a) / 24000
        # Parts of one written word ("e", "-", "mail") become one again.
        joined = []
        for w in words:
            if joined and joined[-1]['open'] and re.match(r"[\w'’-]", w['w']) and not re.search(r'[,.?!:;]$', joined[-1]['w']): joined[-1].update(w=joined[-1]['w'] + w['w'], b=w['b'], open=w['open'])
            else: joined.append(dict(w))
        a = np.concatenate(sound); loud = np.where(np.abs(a) > .012)[0]; first, last = max(0, loud[0] - 1200), min(len(a), loud[-1] + 3600); a = a[first:last]; cut = first / 24000
        said = [{'w': w['w'], 'a': round(max(0, w['a'] - cut), 3), 'b': round(max(0, w['b'] - cut), 3)} for w in joined]
        # What the picture shows may be written another way than it is spoken: same number of words, the same times; otherwise the time is shared out.
        show = l.get('show', l['say']).split()
        if show and len(show) == len(said): said = [{**w, 'w': s} for w, s in zip(said, show)]
        elif show:
            whole, x, new = sum(len(s) + 2 for s in show), said[0]['a'], []; span = said[-1]['b'] - x
            for s in show: d = span * (len(s) + 2) / whole; new.append({'w': s, 'a': round(x, 3), 'b': round(x + d, 3)}); x += d
            said = new
        sf.write(out / name / f"{l['id']}.wav", a, 24000); times[l['id']] = {'seconds': round(len(a) / 24000, 3), 'words': said}
        print(name, l['id'], times[l['id']]['seconds'], ' '.join(w['w'] for w in said))
    (here / 'voices').mkdir(exist_ok=True); (here / 'voices' / f'{name}.json').write_text(json.dumps(times, ensure_ascii=False, indent=1) + '\n', 'utf-8')
