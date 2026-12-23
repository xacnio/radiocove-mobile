//! Converts decoded audio to the device's native rate in stereo, the one format every output accepts.

/// Streaming rate converter with 4-point Hermite interpolation and a stereo downmix.
pub struct Converter {
    out_rate: u32,
    in_rate: u32,
    in_channels: u16,
    /// Last frames of the previous chunk (interpolation needs neighbours across chunks).
    history: Vec<[f32; 2]>,
    /// Read position in `history ++ new frames`, in input frames.
    position: f64,
}

impl Converter {
    pub fn new(out_rate: u32) -> Self {
        Self { out_rate: out_rate.max(8000), in_rate: 0, in_channels: 0, history: Vec::new(), position: 1.0 }
    }

    pub fn out_rate(&self) -> u32 {
        self.out_rate
    }

    pub fn set_out_rate(&mut self, rate: u32) {
        let rate = rate.max(8000);
        if rate != self.out_rate {
            self.out_rate = rate;
            self.reset();
        }
    }

    /// Forget the previous chunk (new station, flush).
    pub fn reset(&mut self) {
        self.history.clear();
        self.position = 1.0;
    }

    /// Interleaved stereo samples at the output rate.
    pub fn process(&mut self, rate: u32, channels: u16, samples: &[f32]) -> Vec<f32> {
        if rate == 0 || channels == 0 || samples.is_empty() {
            return Vec::new();
        }
        if rate != self.in_rate || channels != self.in_channels {
            self.in_rate = rate;
            self.in_channels = channels;
            self.reset();
        }
        let stereo = to_stereo(channels, samples);
        if rate == self.out_rate {
            self.reset();
            return stereo.into_iter().flatten().collect();
        }

        let mut frames = std::mem::take(&mut self.history);
        frames.extend(stereo);
        let step = rate as f64 / self.out_rate as f64;
        let estimate = ((frames.len() as f64) / step) as usize + 2;
        let mut out = Vec::with_capacity(estimate * 2);
        let mut pos = self.position;
        while pos + 2.0 < frames.len() as f64 {
            let i = pos as usize;
            let t = (pos - i as f64) as f32;
            for c in 0..2 {
                out.push(hermite(frames[i - 1][c], frames[i][c], frames[i + 1][c], frames[i + 2][c], t));
            }
            pos += step;
        }
        // Keep the last three frames for the next chunk.
        let keep = frames.len().min(3);
        let drop = frames.len() - keep;
        self.position = (pos - drop as f64).max(1.0);
        self.history = frames.split_off(drop);
        out
    }
}

fn hermite(xm1: f32, x0: f32, x1: f32, x2: f32, t: f32) -> f32 {
    let c1 = 0.5 * (x1 - xm1);
    let c2 = xm1 - 2.5 * x0 + 2.0 * x1 - 0.5 * x2;
    let c3 = 0.5 * (x2 - xm1) + 1.5 * (x0 - x1);
    ((c3 * t + c2) * t + c1) * t + x0
}

/// Mono is duplicated; surround is folded down (front + 0.707 × centre/surround).
fn to_stereo(channels: u16, samples: &[f32]) -> Vec<[f32; 2]> {
    let n = channels as usize;
    samples
        .chunks_exact(n)
        .map(|f| match n {
            1 => [f[0], f[0]],
            2 => [f[0], f[1]],
            // 5.1 / 7.1: FL FR FC LFE SL SR (BL BR).
            6 | 8 => {
                const K: f32 = 0.707;
                let scale = 1.0 / (1.0 + 2.0 * K);
                let (sl, sr) = if n == 8 { (f[4] + f[6], f[5] + f[7]) } else { (f[4], f[5]) };
                [(f[0] + K * f[2] + K * sl) * scale, (f[1] + K * f[2] + K * sr) * scale]
            }
            _ => {
                // Unknown layouts: even channels left, odd right.
                let (mut l, mut r, mut nl, mut nr) = (0.0, 0.0, 0, 0);
                for (i, s) in f.iter().enumerate() {
                    if i % 2 == 0 {
                        l += s;
                        nl += 1;
                    } else {
                        r += s;
                        nr += 1;
                    }
                }
                let l = l / nl.max(1) as f32;
                let r = if nr == 0 { l } else { r / nr as f32 };
                [l, r]
            }
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sine(rate: u32, secs: f32, hz: f32) -> Vec<f32> {
        (0..(rate as f32 * secs) as usize).map(|i| (i as f32 / rate as f32 * hz * std::f32::consts::TAU).sin()).collect()
    }

    #[test]
    fn upsamples_in_chunks_to_the_right_length() {
        let mut c = Converter::new(48000);
        let input = sine(22050, 1.0, 440.0);
        let mut total = 0;
        for chunk in input.chunks(1000) {
            total += c.process(22050, 1, chunk).len() / 2;
        }
        assert!((total as i64 - 48000).abs() < 8, "{total}");
    }

    #[test]
    fn keeps_the_signal_smooth_across_chunks() {
        let mut c = Converter::new(48000);
        let input = sine(44100, 0.2, 440.0);
        let mut out = Vec::new();
        for chunk in input.chunks(2 * 333) {
            out.extend(c.process(44100, 1, chunk));
        }
        let left: Vec<f32> = out.chunks(2).map(|f| f[0]).collect();
        let max_step = left.windows(2).map(|w| (w[1] - w[0]).abs()).fold(0.0, f32::max);
        // A 440 Hz sine at 48 kHz changes by at most 2π·440/48000 ≈ 0.058 per sample.
        assert!(max_step < 0.07, "{max_step}");
    }

    #[test]
    fn same_rate_passes_through_and_downmixes() {
        let mut c = Converter::new(48000);
        let out = c.process(48000, 6, &[1.0, 0.0, 0.0, 0.0, 0.0, 0.0]);
        assert_eq!(out.len(), 2);
        assert!(out[0] > 0.0 && out[1] == 0.0);
    }
}
