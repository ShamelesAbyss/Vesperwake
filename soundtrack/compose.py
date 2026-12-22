"""The Well of Stars / House at the Rainline. Vesperwake, original production source.
Python 3, NumPy, imageio-ffmpeg. From the repository root, run
python soundtrack/compose.py. All excitation, timbres and space are made here.
"""
from pathlib import Path
import subprocess
import numpy as np
from imageio_ffmpeg import get_ffmpeg_exe

RATE = 48000
TAU = np.pi * 2
OUT = Path(__file__).resolve().parent / "runtime"
OUT.mkdir(exist_ok=True)


def timebase(length):
    return np.arange(round(length * RATE), dtype=np.float32) / RATE


def ease(x):
    t = np.clip(x, 0, 1)
    return t*t*(3-2*t)


class Stage:
    def __init__(self, length, loop=False):
        self.loop = loop
        self.rng = np.random.default_rng(19742 if loop else 142)
        self.mix = np.zeros((round(length * RATE), 2), dtype=np.float32)

    def put(self, at, signal, level, pan):
        start = round(at * RATE)
        stereo = signal[:, None] * (np.sqrt([.5-pan*.5, .5+pan*.5]) * level).astype('f')
        count = min(len(signal), len(self.mix)-start)
        self.mix[start:start+count] += stereo[:count]
        if self.loop and count < len(signal):
            self.mix[:len(signal)-count] += stereo[count:]

    def noise(self, at, length, strength, lo, hi, pan=0, rise=.22, tail=.35):
        t = timebase(length)
        spectrum = np.fft.rfft(self.rng.standard_normal(t.size).astype('f'))
        f = np.fft.rfftfreq(t.size, 1/RATE)
        spectrum *= (1-np.exp(-(f/lo)**4))*np.exp(-(f/hi)**2)
        sig = np.fft.irfft(spectrum, n=len(t)).astype('f')
        sig /= sig.std()+1e-9
        self.put(at, sig*ease(t/rise)*ease((length-t)/tail), strength, pan)

    def note(self, instrument, at, pitch, length, strength, pan=0, reverse=False):
        t = timebase(length)
        freq = 440*2**((pitch-69)/12)
        phase = TAU*freq*t
        y = np.zeros_like(t)
        if instrument in ('felt', 'cedar', 'celesta'):
            # Split unisons, stretched steel partials and a short wooden attack.
            piano = instrument == 'felt'
            glass = instrument == 'celesta'
            decay = (1.32 if piano else 1.7 if glass else .86)*(300/freq)**.21
            partials = ([1,.42,.21,.09,.093,.041,.023,.011] if piano else
                        [1,.24,.13,.052,.015] if glass else [1,.55,.17,.033,.082,.021,.031])
            for i, gain in enumerate(partials):
                h = i+1
                ratio = [1,2.006,3.011,4.184,6.78][i] if glass else h*(1+.000073*h*h)
                if ratio*freq > 16800:
                    break
                arg = phase*ratio
                ring = np.sin(arg+.14*i)
                if piano:
                    ring = .53*ring+.47*np.sin(arg*1.00119+.2*i)
                y += gain*ring*np.exp(-t*(1+.43*i)/decay)
            y *= ease(t/(.012 if piano else .003))*ease((length-t)/min(length*.26,.54))
            if not glass:
                self.noise(at, .052, strength*.033, 520, 2800 if piano else 4900, pan, .001, .05)
        elif instrument in ('bow', 'breath', 'horn'):
            # Divisi strings and vocal formants, each with independent attacks.
            vibrato = (.002 if instrument=='bow' else .0009)*freq/5.1
            for detune in [-.0027,.0003,.0029]:
                phi = self.rng.random()*TAU
                throat = phase*(1+detune)+vibrato*np.sin(TAU*t*(5.1+detune*91)+phi)*ease(t/.5)
                for i in range(1,10):
                    hz = freq*i
                    if instrument == 'breath':
                        weight = (.19/i + .29*np.exp(-((hz-595)/160)**2)
                                  + .13*np.exp(-((hz-1060)/180)**2))
                    elif instrument == 'horn':
                        weight = (.64/i+.32*np.exp(-((hz-325)/185)**2))
                    else:
                        weight = i**-1.49 * (1. if i%2 else .76)
                    y += np.sin(throat*i+phi)*float(weight/3)
            y *= ease(t/min(.72,length*.29))*ease((length-t)/min(.9,length*.33))
            y *= .86+.14*np.sin(t*3.4+phi)
        elif instrument == 'pulse':
            y = np.sin(phase+11*(1-np.exp(-t*29)))*np.exp(-t*10)*ease(t/.004)*ease((length-t)/.1)
        else:
            raise ValueError(instrument)
        self.put(at, y[::-1] if reverse else y, strength, pan)

    def print_master(self, name):
        # Sparse early reflections into two independent, damped late fields.
        # The menu's reverberation wraps through sample zero.
        dry = self.mix.copy()
        for ms, gain in [(39,.079),(73,.068),(115,.041),(298,.048),(447,.035)]:
            n = ms*48
            self.mix[n:] += dry[:-n,::-1]*gain
            if self.loop:
                self.mix[:n] += dry[-n:,::-1]*gain
        mono = dry.mean(axis=1)
        del dry
        block = 131072
        for channel in (0,1):
            t = timebase(2.65)
            ir = self.rng.standard_normal(len(t)).astype('f')*np.exp(-t*2.6)*ease((t-.025)/.04)
            ir = np.convolve(ir,np.ones(8,dtype='f')/8,'same')
            impulse = np.fft.rfft(ir*(.28/np.sqrt((ir*ir).sum())/np.sqrt(8)),2*block)
            for offset in range(0,len(mono),block):
                tail = np.fft.irfft(impulse*np.fft.rfft(mono[offset:offset+block],2*block))
                n = min(len(mono)-offset,len(tail))
                self.mix[offset:offset+n,channel] += tail[:n]
                if self.loop:
                    self.mix[:len(tail)-n,channel] += tail[n:]
        if not self.loop:
            self.mix[-24000:] *= ease(np.linspace(1.,0.,24000))[:,None]
        np.tanh(self.mix*2.15,out=self.mix)
        self.mix *= .79/np.max(np.abs(self.mix))
        cmd=[get_ffmpeg_exe(),'-loglevel','error','-y','-f','f32le','-ar',str(RATE),'-ac','2',
             '-i','pipe:0','-map_metadata','-1','-c:a','libvorbis','-q:a','4','-metadata',
             'artist=Vesperwake','-metadata','title='+name,'-fflags','+bitexact',str(OUT/(name+'.ogg'))]
        subprocess.run(cmd,input=self.mix.tobytes(),check=True)
        print(name,len(self.mix),float(np.std(self.mix)),flush=True)


def film():
    s = Stage(30.16)
    n = s.note
    for at,pan in [(0,-.68),(.67,.77)]:
        s.noise(at,16.8,.005,125,630,pan,1.8,4.2)
        s.noise(at+2,7,.0037,1200,6200,-pan,2.5,2.1)
    chords = [(0,[38,57,61,64,66]),(3.2,[35,54,57,62,64]),(6.4,[31,55,59,62,69]),
              (9.6,[33,52,57,62,64]),(12.8,[35,54,59,62,69]),(16,[31,50,55,58,64]),
              (18.32,[30,49,55,57,61]),(21.52,[27,46,52,58,62]),
              (23.68,[33,52,55,61,64]),(25.04,[38,54,57,61,64]),(27.44,[31,50,59,62,66]),
              (28.84,[38,57,61,64,66])]
    for j,(at,c) in enumerate(chords):
        length=chords[j+1][0]-at if j+1<len(chords) else 1.45
        for k,p in enumerate(c):
            dark=6<=j<=8
            n('horn' if dark and not k else 'breath' if dark and k>=2 else 'bow',
              at+.04*k,p,length+.86,.12 if not k else (.081 if dark else .027+j*.003),(-.72+.32*k))
        if not dark:
            n('felt',at+.04,c[0]+12,3.84,.094,-.22)
            for k in range(3):
                n('cedar',at+.38+k*.405,c[k+1],2,.037,.33)
    # A falling fourth answered by two rising steps. Its last note holds
    # through the waterfall, returns in the quartz, then resolves at the title.
    for at,p,v in [(0.22,76,1),(.96,71,.73),(1.38,74,.9),(2.16,78,.82),(3.34,76,.88),
                   (4.51,69,.72),(5.27,71,.75),(6.53,74,1),(7.52,69,.61),(8.09,71,.7),
                   (9.71,73,.74),(10.57,76,.68),(12,78,.57),(12.87,83,.61),(14.41,81,.72),
                   (15.23,78,.53),(16.1,76,.78),(17.34,70,.66),(19.21,61,.58),(22.12,58,.6),
                   (24.98,76,1),(25.66,71,.76),(26,74,.91),(26.73,78,.89),(27.85,76,.81),
                   (28.9,74,.87)]:
        n('felt',at,p,3.44,.141*v,-.13+(p-74)*.016)
    for at,p,pan in [(.41,88,.53),(2.22,90,-.44),(4.23,83,.35),(7.53,86,-.46),
                     (11.8,88,.5),(12.54,90,-.7),(13.11,95,.48),(14.28,93,-.43),
                     (15.37,90,.59),(16,88,-.5),(25.14,88,-.3),(26.74,90,.55),(28.96,86,-.6)]:
        n('celesta',at,p,3.6,.032,pan)
    # Root veil, cave water, deep impact, and eyes opening in the rock.
    s.noise(8.15,3.8,.014,45,380,.15,1.4,1.8)
    s.noise(12.1,5,.004,860,3400,-.42,2.35,1.24)
    s.noise(17.3,7.82,.029,32,114,0,1.25,1.3)
    for at in [18.26,21.66,22.03]:
        n('pulse',at,29,1.24,.129,0)
    for at,p in [(16.04,66),(19.18,58),(22.45,73),(22.49,81)]:
        n('celesta',at,p,2.42,.053,.19,True)
    for side in [-1,1]:
        s.noise(21.47,1.92,.018,132,1630,.64*side,.44,1.21)
        s.noise(23.2,2.3,.008,615,5100,.78*side,1.67,.56)
    s.print_master("well-of-stars")


# Each row is bass plus a hand-voiced guitar shape, in MIDI semitones.
VOICINGS = {'D':(38,54,57,61,64,69),'B':(35,54,57,62,66,71),
            'G':(31,50,55,59,62,69),'A':(33,52,55,59,61,64),
            'e':(40,55,59,62,66,71),'f':(42,57,61,64,69,73),
            'g':(31,50,55,58,62,69),'C':(36,52,55,59,62,66),
            's':(33,52,57,62,64,69),'d':(42,50,57,62,64,69)}
PHRASES = [
    [(0,76),(.98,71),(1.49,74),(2.55,78),(4.08,76),(6.02,69),(6.94,71)],
    [(.45,74),(1.48,69),(2.93,71),(4.03,73),(5.56,76),(6.53,74)],
    [(0,78),(1.56,81),(2.59,83),(4.07,78),(5.04,76),(6.09,74)],
    [(0,71),(1,69),(1.5,66),(2.94,64),(4.06,66),(6.1,62)],
    [(.52,83),(1.46,81),(2.04,78),(3.55,76),(4.93,74),(5.57,78),(6.03,76)],
    [(0,76),(1.57,79),(2.48,76),(3.55,74),(4.52,73),(5.02,69),(6.6,71)],
    [(0,71),(2.04,74),(3.45,78),(5,76),(6.5,73)],
    [(.5,69),(1.54,66),(2,64),(3.45,62),(4.52,61),(5.04,64)]
]


def rainline():
    s = Stage(192,loop=True)
    n = s.note
    for i in range(32):
        s.noise(i*6,9,.0023,200,1190,.47*(-1)**i,3,3)
    sections=[('DBGAdeGsDBGAefGA',[0,1,2,3,0,4,5,6]),
              ('GdBeGdCAefBAGgsA',[4,2,1,6,5,4,7,3]),
              ('BfeGdBCsGdeABGsA',[2,6,5,7,4,3,6,1]),
              ('DBGAdeGsDBGeGgsA',[0,1,4,6,0,3,7,6])]
    for section,(changes,lines) in enumerate(sections):
        for measure,chord in enumerate(changes):
            i=section*16+measure
            at=3*i
            c=VOICINGS[chord]
            hush=29<=i<33 or i>=60 or i<2
            if i!=63:
                n('felt',at+.012,c[0]+12,3.65,.091 if not hush else .064,-.17)
                n('bow',at,c[0],3.71,.107 if not hush else .067,.05)
            if not hush:
                for j in (1,3,4):
                    n('bow' if section!=2 else 'breath',at+j*.025,c[j],3.91,
                      .035 if section<2 else .044,(j-2.8)*.4)
            if i not in (0,30,31,62,63):
                shape = ([1,3,2,4,5,3],[1,2,4,3,5,2],[2,4,3,5,4,3])[i%3]
                for j,(beat,p) in enumerate(zip([0,.53,1.03,1.55,2.53,3.05],shape)):
                    if (i+j)%9==0 or (hush and j%2): continue
                    n('cedar',at+.75*beat+s.rng.uniform(.008,.034),c[p],
                      1.85,(.055 if j in (0,4) else .032)*s.rng.uniform(.82,1.18),
                      (.37 if section!=2 else -.4))
            if (7<=i<=28 or 36<=i<=56) and not hush:
                for beat in ([0,2.54] if i%4!=3 else [0,1.55,2.99]):
                    n('pulse',at+beat*.75,33,.67,.106)
                for beat in (1.04,3.03):
                    t=at+beat*.75
                    n('pulse',t,55,.22,.028,.12)
                    s.noise(t,.147,.013,590,3720,.19,.004,.136)
                for j in [1,2,3,5,7]:
                    s.noise(at+.375*j+.023*(j%2),.073,.004,4100,9200,
                            -.25 if j%2 else .36,.003,.069)
            if measure%2==0:
                line=PHRASES[lines[measure//2]]
                for j,(beat,p) in enumerate(line):
                    if i>=60 and j>2: continue
                    t=at+beat*.75+.092+s.rng.uniform(-.018,.018)
                    velocity=.103*(1 if not j else s.rng.uniform(.63,.91))
                    n('felt',t,p-12 if section==2 else p,3.21,velocity,-.16)
                    if j==0 and i%4==0 or (section==1 and j==4):
                        n('celesta',t+.055,p+12,3.7,.023,.47)
            if section in (1,3) and measure in (3,7,11,13):
                for j,p in enumerate([c[4],c[3],c[2]]):
                    n('bow',at+.26+j*.61,p+12,1.55,.047,.33)
    # A suspended ninth sustains across the wrap into D major.
    for pitch in (52,57,64):
        n('bow',189.6,pitch,4.7,.028,.32)
    s.print_master("house-at-the-rainline")


if __name__ == "__main__":
    film()
    rainline()
