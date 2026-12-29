"""Reads what Android notes when it looks at a program many times a second ("am profile start --sampling"), and tells what the main thread was doing: for each
function of the app how much of the time it was on the way (with all it called), and which functions of the platform took it at the end."""
import collections, struct, sys

def tell(path, most=45):
    raw = open(path, 'rb').read(); cut = raw.index(b'*end\n') + 5; head = raw[:cut].decode('utf-8', 'replace').splitlines()
    names, threads, part = {}, {}, ''
    for l in head:
        if l.startswith('*'): part = l[1:]; continue
        if part == 'threads': k, _, v = l.partition('\t'); threads[int(k)] = v
        elif part == 'methods':
            f = l.split('\t'); names[int(f[0], 16)] = f[1] + '.' + f[2]
    main = next(k for k, v in threads.items() if v == 'main')
    b = raw[cut:]; assert b[:4] == b'SLOW'; version, start = struct.unpack('<HH', b[4:8]); size = struct.unpack('<H', b[16:18])[0] if version >= 3 else 10
    wall = size - 4 if size >= 14 else 6 # the clock on the wall stands last
    at = start; stack = []; last = None; whole = collections.Counter(); own = collections.Counter(); total = 0
    while at + size <= len(b):
        t, m = struct.unpack('<HI', b[at:at + 6]); cpu = struct.unpack('<I', b[at + 6:at + 10])[0]; at += size
        if t != main: continue
        if last is not None and stack:
            d = cpu - last
            if 0 < d < 10_000_000:
                total += d; own[stack[-1]] += d
                for n in set(stack): whole[n] += d
        last = cpu; what = m & 3; n = names.get(m & ~3, hex(m & ~3))
        if what == 0: stack.append(n)
        elif stack:
            while stack and stack.pop() != n: pass
    if not total: return print('   nothing noted')
    print(f'   the main thread worked {total / 1000:.0f} ms while it was looked at')
    for title, c, only in (('of the app, with all they call', whole, 'app.relay'), ('of Compose, with all they call', whole, 'androidx'), ('at the end', own, '')):
        print(f'   functions {title}:')
        for n, d in [x for x in c.most_common() if x[0].startswith(only)][:most]: print(f'     {100 * d / total:5.1f} %  {n}')
    sys.stdout.flush()

if __name__ == '__main__': tell(sys.argv[1])
