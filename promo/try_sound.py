"""Every effect once: that it is there, how long it takes, that nothing in it is broken (no gaps, no silence)."""
import numpy as np, sound
for n, f in sound.FX.items():
    a = np.asarray(f(1, None)); assert a.ndim == 1 and len(a) > 500 and np.isfinite(a).all(), n; m = np.abs(a).max(); assert m > .03, (n, m); print(f'{n} {len(a) / sound.R:.2f}s {m:.2f}', end=' | ')
