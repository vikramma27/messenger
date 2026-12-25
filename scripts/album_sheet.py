"""The album of the app: pictures of every feature from the real app, on numbered sheets, with an index.

  python scripts/album_sheet.py --out FOLDER --build 51577091258      takes new pictures (ten runs at GitHub, four at a time) and makes the sheets
  python scripts/album_sheet.py --out FOLDER                          only makes the sheets from the pictures already in FOLDER
  options: --ref BRANCH (the scripts to run, default: this branch), --only 2,4 (only these of the ten runs, others' pictures stay),
           --dark, --runs 1:ID,2:ID (wait for runs already started)
--build is the number of a finished Build run that was started by hand (it has the artifacts app and app-second).
Needs gh signed in and Pillow. Nothing opens on this computer."""
import argparse, glob, json, os, re, shutil, subprocess, sys, time
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, 'device'))
from album_list import LIST, NEVER, RUNS, file_name

QUIET = {'creationflags': 0x08000000} if os.name == 'nt' else {}
_at = {}


def said_by(*a, env=None, t=600):
    return subprocess.run(['gh', *a], cwd=HERE, capture_output=True, text=True, encoding='utf-8', errors='replace', env=env, timeout=t, **QUIET)


def repo():
    """Which repository this is: from the environment at GitHub, else from gh and the copy's own remote."""
    if 'name' not in _at:
        name = os.environ.get('GITHUB_REPOSITORY') or said_by('repo', 'view', '--json', 'nameWithOwner', '-q', '.nameWithOwner').stdout.strip()
        if not name:
            raise SystemExit('which repository is this? set GITHUB_REPOSITORY, or sign gh in')
        _at['name'] = name
    return _at['name']


def gh(*a, ok=True, t=600):
    env = dict(os.environ)
    if not env.get('GH_TOKEN'):  # several accounts may be signed in: the owner's is used where there is one
        token = said_by('auth', 'token', '-u', repo().split('/')[0]).stdout.strip()
        if token:
            env['GH_TOKEN'] = token
    for _ in range(40):  # GitHub's hourly limit is shared with everything else the account does: wait for it
        r = said_by(*a, env=env, t=t)
        if not (r.returncode and 'rate limit' in r.stderr):
            break
        print('GitHub limit reached, waiting two minutes', flush=True); time.sleep(120)
    if ok and r.returncode:
        raise SystemExit(f'gh {" ".join(a[:4])}: {r.stderr[:400]}')
    return r.stdout


def runs_of(ref):
    return json.loads(gh('run', 'list', '--repo', repo(), '--branch', ref, '--event', 'workflow_dispatch', '--limit', '30', '--json', 'databaseId,status,conclusion'))


def start(a, i):
    before = {r['databaseId'] for r in runs_of(a.ref)}
    said = gh('workflow', 'run', 'build.yml', '--repo', repo(), '--ref', a.ref, '-f', f'play={RUNS[i - 1]}', '-f', f'build={a.build}',
              '-f', 'size=1080x2340/450', '-f', f'dark={"true" if a.dark else "false"}')
    m = re.search(r'/runs/(\d+)', said)
    n = int(m.group(1)) if m else None
    for _ in range(30):
        if n:
            break
        time.sleep(4)
        n = next((r['databaseId'] for r in runs_of(a.ref) if r['databaseId'] not in before), None)
    print(f'run {i}: {n}  {RUNS[i - 1]}', flush=True)
    return n


def follow(a, waiting, queue):
    """Waits for the runs, four at a time, and puts every run's pictures into its own folder."""
    while waiting or queue:
        while queue and len(waiting) < 4:
            i = queue.pop(0)
            waiting[i] = start(a, i)
        time.sleep(120)
        for i, n in list(waiting.items()):
            r = json.loads(gh('run', 'view', str(n), '--repo', repo(), '--json', 'status,conclusion', ok=False) or '{}')
            if r.get('status') != 'completed':
                continue
            del waiting[i]
            d = os.path.join(a.out, f'run{i}')
            if os.path.isdir(d):
                shutil.move(d, f'{d}-before-{int(time.time())}')
            gh('run', 'download', str(n), '--repo', repo(), '-n', 'pictures', '-D', d, ok=False)
            print(f'run {i} ({n}) ended {r.get("conclusion")}, {len(glob.glob(d + "/*.png"))} files', flush=True)


def gather(a):
    """The newest picture of each number out of all runs, and why the others are missing."""
    pics, why = os.path.join(a.out, 'pictures'), {}
    os.makedirs(pics, exist_ok=True)
    for d in sorted(glob.glob(os.path.join(a.out, 'run*') + os.sep), key=os.path.getmtime):  # later visits win
        for f in glob.glob(d + '/missed-*.json'):
            why.update(json.load(open(f, encoding='utf-8')))
        for f in glob.glob(d + '/[0-9][0-9][0-9]-*.png'):
            shutil.copyfile(f, os.path.join(pics, os.path.basename(f)))
    return pics, why


def font(size, bold=False):
    for f in (('segoeuib.ttf', 'arialbd.ttf', 'DejaVuSans-Bold.ttf') if bold else ('segoeui.ttf', 'arial.ttf', 'DejaVuSans.ttf')):
        try: return ImageFont.truetype(f, size)
        except OSError: pass
    return ImageFont.load_default()


def sheets(a):
    pics, why = gather(a)
    out = os.path.join(a.out, 'sheets')
    os.makedirs(out, exist_ok=True)
    for f in glob.glob(out + '/*.jpg'):
        os.remove(f)  # made again from the pictures, every time
    areas = list(dict.fromkeys(area for _, area, *_ in LIST))
    index, made, black = [], 0, []
    where = {}
    for area in areas:
        have = [x for x in LIST if x[1] == area and os.path.exists(os.path.join(pics, file_name(f'{x[1]}-{x[2]}')))]
        for k in range(0, len(have), 6):
            made += 1
            name = f'{made:02d}-{area}-{k // 6 + 1}.jpg'
            W, CW, CH, CAP, HEAD = 1600, 533, 1100, 70, 70
            group = have[k:k + 6]
            sheet = Image.new('RGB', (W, HEAD + (CH + CAP) * ((len(group) + 2) // 3)), (236, 233, 226))
            d = ImageDraw.Draw(sheet)
            d.text((24, 16), f'Sheet {made}  -  {area}', fill=(28, 28, 28), font=font(32, True))
            for i, (n, ar, slug, line, caption) in enumerate(group):
                x, y = (i % 3) * CW, HEAD + (i // 3) * (CH + CAP)
                im = Image.open(os.path.join(pics, file_name(f'{ar}-{slug}'))).convert('RGB')
                small = im.resize((54, 117)).convert('L')
                if sum(1 for v in small.tobytes() if v < 8) > 0.9 * 54 * 117:
                    black.append(file_name(f'{ar}-{slug}'))
                im.thumbnail((CW - 30, CH - 10), Image.LANCZOS)
                sheet.paste(im, (x + (CW - im.width) // 2, y))
                d.text((x + CW // 2, y + CH + 8), f'{n:03d}  {caption}', fill=(28, 28, 28), font=font(26), anchor='ma')
                where[n] = name
            sheet.save(os.path.join(out, name), 'JPEG', quality=85)
    for n, area, slug, line, caption in LIST:
        key = f'{area}-{slug}'
        if n in where:
            tail = f'{file_name(key)}  (sheet {where[n]})' + ('  - PICTURE IS BLACK' if file_name(key) in black else '')
        else:
            tail = 'not reached: ' + NEVER.get(key, why.get(key, 'no run has taken it'))
        index.append(f'{n:03d} | {area}: {caption} | requirement line {line} | {tail}')
    head = f'Album: {len(where)} of {len(LIST)} pictures, {made} sheets, {len(black)} black.'
    open(os.path.join(a.out, 'index.txt'), 'w', encoding='utf-8').write(head + '\n\n' + '\n'.join(index) + '\n')
    print(head, '->', a.out)


if __name__ == '__main__':
    p = argparse.ArgumentParser()
    p.add_argument('--out', required=True)
    p.add_argument('--build')
    p.add_argument('--ref', default=subprocess.run(['git', '-C', HERE, 'branch', '--show-current'], capture_output=True, text=True, **QUIET).stdout.strip())
    p.add_argument('--only')
    p.add_argument('--dark', action='store_true')
    p.add_argument('--runs', help='numbers of runs already started, as i:id,i:id')
    a = p.parse_args()
    a.out = os.path.abspath(a.out)  # gh works in another folder than the one this was started in
    os.makedirs(a.out, exist_ok=True)
    if a.runs:
        follow(a, {int(i): int(n) for i, n in (x.split(':') for x in a.runs.split(','))}, [])
    elif a.build:
        follow(a, {}, [int(x) for x in a.only.split(',')] if a.only else list(range(1, len(RUNS) + 1)))
    sheets(a)
