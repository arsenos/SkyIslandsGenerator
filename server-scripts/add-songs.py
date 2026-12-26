# Pull #43: used by Add-Songs.bat. Every .wav, .mp3 or .flac in the folder becomes an .ogg; an .ogg that is there already is left alone.
import os, re, sys
import numpy as np, soundfile as sf

folder = os.path.abspath(sys.argv[1])
done = 0
for name in sorted(os.listdir(folder)):
    base, kind = os.path.splitext(name)
    if kind.lower() not in ('.wav', '.mp3', '.flac'): continue
    path = os.path.join(folder, name)
    out = os.path.join(folder, re.sub(r'[ -]+', '_', base) + '.ogg')
    if os.path.exists(out):
        print('Skipped, there is already an .ogg:', name); continue
    try:
        d, rate = sf.read(path, always_2d=True, dtype='float32')
        if d.shape[1] > 2: d = d[:, :2]
        loud = np.sqrt((d ** 2).mean()); peak = abs(d).max()
        if peak == 0: raise ValueError('it is silent')
        d = d * min(10 ** (-13 / 20) / loud, 0.95 / peak)   # as loud as our own songs, never distorted
        if rate not in (44100, 48000):
            n = int(len(d) * 48000 / rate)
            d = np.stack([np.interp(np.arange(n) * rate / 48000, np.arange(len(d)), d[:, c]) for c in range(d.shape[1])], 1).astype('float32'); rate = 48000
        with sf.SoundFile(out + '.part', 'w', rate, d.shape[1], format='OGG', subtype='VORBIS') as f:
            for i in range(0, len(d), rate): f.write(d[i:i + rate])
        os.replace(out + '.part', out)
        os.makedirs(os.path.join(folder, 'originals'), exist_ok=True)
        keep = os.path.join(folder, 'originals', name)
        if not os.path.exists(keep): os.rename(path, keep)
        done += 1
        print('OK:', os.path.basename(out), '%d:%02d' % divmod(round(len(d) / rate), 60), '%.1f MB' % (os.path.getsize(out) / 1e6))
    except Exception as e:
        print('FAILED:', name, '-', e)
print(done, 'new song(s) in', folder)
