#include <jni.h>
#include <android/bitmap.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

static inline int reflect101(int idx, int len) {
    if (len <= 1) return 0;
    while (idx < 0 || idx >= len) {
        if (idx < 0) idx = -idx;
        if (idx >= len) idx = 2 * len - 2 - idx;
    }
    return idx;
}

static void gaussian_blur_3x3(const uint8_t *restrict src, uint8_t *restrict dst, int w, int h) {
    uint16_t *tmp = (uint16_t *)malloc((size_t)w * (size_t)h * sizeof(uint16_t));
    if (!tmp) {
        memcpy(dst, src, (size_t)w * (size_t)h);
        return;
    }

    // Horizontal pass: [1, 2, 1]
    for (int y = 0; y < h; ++y) {
        const uint8_t *row = src + (size_t)y * w;
        uint16_t *trow = tmp + (size_t)y * w;
        if (w == 1) {
            trow[0] = (uint16_t)(row[0] * 4u);
        } else {
            trow[0] = (uint16_t)(row[1] + row[0] * 2u + row[1]);
            for (int x = 1; x < w - 1; ++x) {
                trow[x] = (uint16_t)(row[x - 1] + row[x] * 2u + row[x + 1]);
            }
            trow[w - 1] = (uint16_t)(row[w - 2] + row[w - 1] * 2u + row[w - 2]);
        }
    }

    // Vertical pass: [1, 2, 1] / 16 with rounding
    for (int y = 0; y < h; ++y) {
        const uint16_t *r0 = tmp + (size_t)reflect101(y - 1, h) * w;
        const uint16_t *r1 = tmp + (size_t)y * w;
        const uint16_t *r2 = tmp + (size_t)reflect101(y + 1, h) * w;
        uint8_t *drow = dst + (size_t)y * w;
        for (int x = 0; x < w; ++x) {
            uint32_t v = (uint32_t)r0[x] + ((uint32_t)r1[x] << 1) + (uint32_t)r2[x] + 8u;
            drow[x] = (uint8_t)(v >> 4);
        }
    }

    free(tmp);
}

static void normalize_minmax(uint8_t *data, size_t count) {
    if (count == 0) return;
    uint8_t minv = 255, maxv = 0;
    for (size_t i = 0; i < count; ++i) {
        uint8_t v = data[i];
        if (v < minv) minv = v;
        if (v > maxv) maxv = v;
    }
    if (maxv <= minv) return;

    uint8_t lut[256];
    double scale = 255.0 / (double)(maxv - minv);
    for (int v = minv; v <= maxv; ++v) {
        int mapped = (int)lrint((double)(v - minv) * scale);
        if (mapped < 0) mapped = 0;
        if (mapped > 255) mapped = 255;
        lut[v] = (uint8_t)mapped;
    }
    for (size_t i = 0; i < count; ++i) {
        data[i] = lut[data[i]];
    }
}

static int resize_bilinear(const uint8_t *restrict src, int srcW, int srcH,
                           uint8_t *restrict dst, int dstW, int dstH) {
    if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return 0;
    if (srcW == dstW && srcH == dstH) {
        memcpy(dst, src, (size_t)srcW * (size_t)srcH);
        return 1;
    }

    int *x0 = (int *)malloc((size_t)dstW * sizeof(int));
    int *x1 = (int *)malloc((size_t)dstW * sizeof(int));
    float *wx = (float *)malloc((size_t)dstW * sizeof(float));
    if (!x0 || !x1 || !wx) {
        free(x0);
        free(x1);
        free(wx);
        return 0;
    }

    double scaleX = (double)srcW / (double)dstW;
    double scaleY = (double)srcH / (double)dstH;

    for (int x = 0; x < dstW; ++x) {
        double fx = ((double)x + 0.5) * scaleX - 0.5;
        int ix = (int)floor(fx);
        double frac = fx - (double)ix;
        if (ix < 0) {
            ix = 0;
            frac = 0.0;
        }
        int ix1 = ix + 1;
        if (ix >= srcW - 1) {
            ix = srcW - 1;
            ix1 = srcW - 1;
            frac = 0.0;
        }
        x0[x] = ix;
        x1[x] = ix1;
        wx[x] = (float)frac;
    }

    for (int y = 0; y < dstH; ++y) {
        double fy = ((double)y + 0.5) * scaleY - 0.5;
        int iy = (int)floor(fy);
        double fracY = fy - (double)iy;
        if (iy < 0) {
            iy = 0;
            fracY = 0.0;
        }
        int iy1 = iy + 1;
        if (iy >= srcH - 1) {
            iy = srcH - 1;
            iy1 = srcH - 1;
            fracY = 0.0;
        }
        float wy = (float)fracY;
        float invWy = 1.0f - wy;

        const uint8_t *row0 = src + (size_t)iy * srcW;
        const uint8_t *row1 = src + (size_t)iy1 * srcW;
        uint8_t *drow = dst + (size_t)y * dstW;

        for (int x = 0; x < dstW; ++x) {
            float fx = wx[x];
            float invFx = 1.0f - fx;
            int ix0 = x0[x];
            int ix1 = x1[x];
            float top = row0[ix0] * invFx + row0[ix1] * fx;
            float bot = row1[ix0] * invFx + row1[ix1] * fx;
            int val = (int)(top * invWy + bot * wy + 0.5f);
            if (val < 0) val = 0;
            if (val > 255) val = 255;
            drow[x] = (uint8_t)val;
        }
    }

    free(x0);
    free(x1);
    free(wx);
    return 1;
}

// ==================== Fast Precomputed-Twiddle 2D Stockham FFT (Radix 2, 3, 5) ====================

static int next_smooth_235(int n) {
    if (n <= 1) return 1;
    int cand = n;
    for (;;) {
        int x = cand;
        while ((x & 1) == 0) x >>= 1;
        while (x % 3 == 0) x /= 3;
        while (x % 5 == 0) x /= 5;
        if (x == 1) return cand;
        cand++;
    }
}

typedef struct {
    float re;
    float im;
} cpxf_t;

typedef struct {
    int n;
    int numStages;
    int radix[32];
    int s[32];
    int m[32];
    int twOff[32];
    cpxf_t *tw;
} fft_plan_t;

static int fft_plan_init(fft_plan_t *plan, int n, int inverse) {
    memset(plan, 0, sizeof(*plan));
    plan->n = n;
    if (n <= 1) return 1;

    int rem = n, s = 1, totalTw = 0, st = 0;
    while (rem > 1) {
        int r;
        if ((rem & 1) == 0) r = 2;
        else if (rem % 3 == 0) r = 3;
        else r = 5;
        int m = rem / r;
        plan->radix[st] = r;
        plan->s[st] = s;
        plan->m[st] = m;
        plan->twOff[st] = totalTw;
        totalTw += s;
        s *= r;
        rem = m;
        st++;
    }
    plan->numStages = st;
    plan->tw = (cpxf_t *)malloc((size_t)totalTw * sizeof(cpxf_t));
    if (!plan->tw) return 0;

    double sign = inverse ? 1.0 : -1.0;
    for (int i = 0; i < st; ++i) {
        int si = plan->s[i];
        int rsi = plan->radix[i] * si;
        double base = sign * (2.0 * M_PI / (double)rsi);
        cpxf_t *dst = plan->tw + plan->twOff[i];
        for (int p = 0; p < si; ++p) {
            double ang = base * (double)p;
            dst[p].re = (float)cos(ang);
            dst[p].im = (float)sin(ang);
        }
    }
    return 1;
}

static void fft_plan_free(fft_plan_t *plan) {
    free(plan->tw);
    plan->tw = NULL;
}

static void fft_1d_exec(const fft_plan_t *plan, cpxf_t *restrict data, cpxf_t *restrict work, int inverse) {
    int n = plan->n;
    if (n <= 1) return;

    const float sign = inverse ? 1.0f : -1.0f;
    const float s3s = sign * 0.86602540378443864676f;
    const float C5_1 = 0.30901699437494742410f;
    const float s1s = sign * 0.95105651629515357212f;
    const float C5_2 = -0.80901699437494742410f;
    const float s2s = sign * 0.58778525229247312917f;

    cpxf_t *in = data;
    cpxf_t *out = work;

    for (int st = 0; st < plan->numStages; ++st) {
        int r = plan->radix[st];
        int s = plan->s[st];
        int m = plan->m[st];
        const cpxf_t *restrict tw = plan->tw + plan->twOff[st];

        if (r == 2) {
            for (int k = 0; k < m; ++k) {
                const cpxf_t *restrict i0 = in + (size_t)k * s;
                const cpxf_t *restrict i1 = in + (size_t)(m + k) * s;
                cpxf_t *restrict o0 = out + (size_t)(k * 2) * s;
                cpxf_t *restrict o1 = o0 + s;
                for (int p = 0; p < s; ++p) {
                    float wr = tw[p].re, wi = tw[p].im;
                    float a0r = i0[p].re, a0i = i0[p].im;
                    float a1r = i1[p].re, a1i = i1[p].im;
                    float b1r = a1r * wr - a1i * wi;
                    float b1i = a1r * wi + a1i * wr;
                    o0[p].re = a0r + b1r;
                    o0[p].im = a0i + b1i;
                    o1[p].re = a0r - b1r;
                    o1[p].im = a0i - b1i;
                }
            }
        } else if (r == 3) {
            for (int k = 0; k < m; ++k) {
                const cpxf_t *restrict i0 = in + (size_t)k * s;
                const cpxf_t *restrict i1 = in + (size_t)(m + k) * s;
                const cpxf_t *restrict i2 = in + (size_t)(2 * m + k) * s;
                cpxf_t *restrict o0 = out + (size_t)(k * 3) * s;
                cpxf_t *restrict o1 = o0 + s;
                cpxf_t *restrict o2 = o1 + s;
                for (int p = 0; p < s; ++p) {
                    float w1r = tw[p].re, w1i = tw[p].im;
                    float w2r = w1r * w1r - w1i * w1i;
                    float w2i = 2.0f * w1r * w1i;
                    float a0r = i0[p].re, a0i = i0[p].im;
                    float b1r = i1[p].re * w1r - i1[p].im * w1i;
                    float b1i = i1[p].re * w1i + i1[p].im * w1r;
                    float b2r = i2[p].re * w2r - i2[p].im * w2i;
                    float b2i = i2[p].re * w2i + i2[p].im * w2r;
                    float sr = b1r + b2r, si = b1i + b2i;
                    float dr = b1r - b2r, di = b1i - b2i;
                    float m1r = a0r - 0.5f * sr, m1i = a0i - 0.5f * si;
                    float m2r = -s3s * di, m2i = s3s * dr;
                    o0[p].re = a0r + sr;
                    o0[p].im = a0i + si;
                    o1[p].re = m1r + m2r;
                    o1[p].im = m1i + m2i;
                    o2[p].re = m1r - m2r;
                    o2[p].im = m1i - m2i;
                }
            }
        } else {
            for (int k = 0; k < m; ++k) {
                const cpxf_t *restrict i0 = in + (size_t)k * s;
                const cpxf_t *restrict i1 = in + (size_t)(m + k) * s;
                const cpxf_t *restrict i2 = in + (size_t)(2 * m + k) * s;
                const cpxf_t *restrict i3 = in + (size_t)(3 * m + k) * s;
                const cpxf_t *restrict i4 = in + (size_t)(4 * m + k) * s;
                cpxf_t *restrict o0 = out + (size_t)(k * 5) * s;
                cpxf_t *restrict o1 = o0 + s;
                cpxf_t *restrict o2 = o1 + s;
                cpxf_t *restrict o3 = o2 + s;
                cpxf_t *restrict o4 = o3 + s;
                for (int p = 0; p < s; ++p) {
                    float w1r = tw[p].re, w1i = tw[p].im;
                    float w2r = w1r * w1r - w1i * w1i, w2i = 2.0f * w1r * w1i;
                    float w3r = w2r * w1r - w2i * w1i, w3i = w2r * w1i + w2i * w1r;
                    float w4r = w2r * w2r - w2i * w2i, w4i = 2.0f * w2r * w2i;
                    float a0r = i0[p].re, a0i = i0[p].im;
                    float b1r = i1[p].re * w1r - i1[p].im * w1i, b1i = i1[p].re * w1i + i1[p].im * w1r;
                    float b2r = i2[p].re * w2r - i2[p].im * w2i, b2i = i2[p].re * w2i + i2[p].im * w2r;
                    float b3r = i3[p].re * w3r - i3[p].im * w3i, b3i = i3[p].re * w3i + i3[p].im * w3r;
                    float b4r = i4[p].re * w4r - i4[p].im * w4i, b4i = i4[p].re * w4i + i4[p].im * w4r;
                    float t1r = b1r + b4r, t1i = b1i + b4i;
                    float t2r = b2r + b3r, t2i = b2i + b3i;
                    float t3r = b1r - b4r, t3i = b1i - b4i;
                    float t4r = b2r - b3r, t4i = b2i - b3i;
                    float m1r = a0r + C5_1 * t1r + C5_2 * t2r, m1i = a0i + C5_1 * t1i + C5_2 * t2i;
                    float m2r = a0r + C5_2 * t1r + C5_1 * t2r, m2i = a0i + C5_2 * t1i + C5_1 * t2i;
                    float n1r = s1s * t3r + s2s * t4r, n1i = s1s * t3i + s2s * t4i;
                    float n2r = s2s * t3r - s1s * t4r, n2i = s2s * t3i - s1s * t4i;
                    o0[p].re = a0r + t1r + t2r;
                    o0[p].im = a0i + t1i + t2i;
                    o1[p].re = m1r - n1i;
                    o1[p].im = m1i + n1r;
                    o4[p].re = m1r + n1i;
                    o4[p].im = m1i - n1r;
                    o2[p].re = m2r - n2i;
                    o2[p].im = m2i + n2r;
                    o3[p].re = m2r + n2i;
                    o3[p].im = m2i - n2r;
                }
            }
        }

        cpxf_t *swap = in;
        in = out;
        out = swap;
    }

    if (in != data) {
        memcpy(data, in, (size_t)n * sizeof(cpxf_t));
    }
    if (inverse) {
        float invN = 1.0f / (float)n;
        for (int i = 0; i < n; ++i) {
            data[i].re *= invN;
            data[i].im *= invN;
        }
    }
}

static int fft_2d(cpxf_t *buf, int w, int h, int inverse) {
    fft_plan_t planW, planH;
    if (!fft_plan_init(&planW, w, inverse)) return 0;
    if (!fft_plan_init(&planH, h, inverse)) {
        fft_plan_free(&planW);
        return 0;
    }

    int maxDim = (w > h) ? w : h;
    cpxf_t *work = (cpxf_t *)malloc((size_t)maxDim * sizeof(cpxf_t));
    cpxf_t *col = (cpxf_t *)malloc((size_t)h * sizeof(cpxf_t));
    if (!work || !col) {
        free(work);
        free(col);
        fft_plan_free(&planW);
        fft_plan_free(&planH);
        return 0;
    }

    for (int y = 0; y < h; ++y) {
        fft_1d_exec(&planW, buf + (size_t)y * w, work, inverse);
    }

    for (int x = 0; x < w; ++x) {
        for (int y = 0; y < h; ++y) {
            col[y] = buf[(size_t)y * w + x];
        }
        fft_1d_exec(&planH, col, work, inverse);
        for (int y = 0; y < h; ++y) {
            buf[(size_t)y * w + x] = col[y];
        }
    }

    free(work);
    free(col);
    fft_plan_free(&planW);
    fft_plan_free(&planH);
    return 1;
}

// ==================== TM_CCOEFF_NORMED Core ====================

static int compute_ccoeff_normed(
    const uint8_t *src, int srcStride, int roiX, int roiY, int roiW, int roiH,
    const uint8_t *tpl, int tplW, int tplH,
    float *outMap
) {
    int resW = roiW - tplW + 1;
    int resH = roiH - tplH + 1;
    if (resW <= 0 || resH <= 0 || tplW <= 0 || tplH <= 0) return 0;

    size_t tplN = (size_t)tplW * (size_t)tplH;
    double tplSum = 0.0;
    for (size_t i = 0; i < tplN; ++i) {
        tplSum += (double)tpl[i];
    }
    double tplMean = tplSum / (double)tplN;

    float *tplZero = (float *)malloc(tplN * sizeof(float));
    if (!tplZero) return 0;

    double tplEnergy = 0.0;
    for (size_t i = 0; i < tplN; ++i) {
        double d = (double)tpl[i] - tplMean;
        tplZero[i] = (float)d;
        tplEnergy += d * d;
    }

    size_t resCount = (size_t)resW * (size_t)resH;
    if (tplEnergy <= 1e-12) {
        memset(outMap, 0, resCount * sizeof(float));
        free(tplZero);
        return 1;
    }

    // Build exact 64-bit integer integral images for sum(I) and sum(I^2) over ROI
    int intW = roiW + 1;
    int intH = roiH + 1;
    size_t intCount = (size_t)intW * (size_t)intH;
    uint64_t *sumI = (uint64_t *)calloc(intCount, sizeof(uint64_t));
    uint64_t *sumI2 = (uint64_t *)calloc(intCount, sizeof(uint64_t));
    if (!sumI || !sumI2) {
        free(tplZero);
        free(sumI);
        free(sumI2);
        return 0;
    }

    for (int y = 0; y < roiH; ++y) {
        const uint8_t *srow = src + (size_t)(roiY + y) * srcStride + roiX;
        uint64_t *cur1 = sumI + (size_t)(y + 1) * intW;
        uint64_t *prev1 = sumI + (size_t)y * intW;
        uint64_t *cur2 = sumI2 + (size_t)(y + 1) * intW;
        uint64_t *prev2 = sumI2 + (size_t)y * intW;
        uint64_t rs1 = 0, rs2 = 0;
        for (int x = 0; x < roiW; ++x) {
            uint64_t v = srow[x];
            rs1 += v;
            rs2 += v * v;
            cur1[x + 1] = prev1[x + 1] + rs1;
            cur2[x + 1] = prev2[x + 1] + rs2;
        }
    }

    double invN = 1.0 / (double)tplN;

    // Choose direct spatial correlation for small templates, 1-buffer 2D FFT otherwise
    if (tplN <= 128 || resCount <= 64) {
        for (int y = 0; y < resH; ++y) {
            for (int x = 0; x < resW; ++x) {
                double num = 0.0;
                for (int ty = 0; ty < tplH; ++ty) {
                    const uint8_t *srow = src + (size_t)(roiY + y + ty) * srcStride + (roiX + x);
                    const float *trow = tplZero + (size_t)ty * tplW;
                    float rowDot = 0.0f;
                    for (int tx = 0; tx < tplW; ++tx) {
                        rowDot += (float)srow[tx] * trow[tx];
                    }
                    num += (double)rowDot;
                }

                int x0 = x, y0 = y, x1 = x + tplW, y1 = y + tplH;
                uint64_t s1 = sumI[(size_t)y1 * intW + x1] - sumI[(size_t)y0 * intW + x1]
                            - sumI[(size_t)y1 * intW + x0] + sumI[(size_t)y0 * intW + x0];
                uint64_t s2 = sumI2[(size_t)y1 * intW + x1] - sumI2[(size_t)y0 * intW + x1]
                            - sumI2[(size_t)y1 * intW + x0] + sumI2[(size_t)y0 * intW + x0];

                double wndVar = (double)s2 - ((double)s1 * (double)s1) * invN;
                float val = 0.0f;
                if (wndVar > 1e-12) {
                    double denom = sqrt(wndVar * tplEnergy);
                    if (denom > 1e-12) {
                        double c = num / denom;
                        if (c > 1.0) c = 1.0;
                        else if (c < -1.0) c = -1.0;
                        val = (float)c;
                    }
                }
                outMap[(size_t)y * resW + x] = val;
            }
        }
    } else {
        int fftW = next_smooth_235(roiW);
        int fftH = next_smooth_235(roiH);
        size_t fftCount = (size_t)fftW * (size_t)fftH;

        // Pack both real signals into one complex buffer: Z = (I - roiMean) + i * T'.
        // Saves 50% RAM and cuts forward FFT count from 2 to 1 via Hermitian unpacking.
        cpxf_t *bufZ = (cpxf_t *)calloc(fftCount, sizeof(cpxf_t));
        if (!bufZ) {
            free(tplZero);
            free(sumI);
            free(sumI2);
            return 0;
        }

        double roiTotal = (double)sumI[(size_t)roiH * intW + roiW];
        float roiMean = (float)(roiTotal / ((double)roiW * (double)roiH));

        for (int y = 0; y < roiH; ++y) {
            const uint8_t *srow = src + (size_t)(roiY + y) * srcStride + roiX;
            cpxf_t *drow = bufZ + (size_t)y * fftW;
            for (int x = 0; x < roiW; ++x) {
                drow[x].re = (float)srow[x] - roiMean;
            }
        }

        for (int y = 0; y < tplH; ++y) {
            const float *trow = tplZero + (size_t)y * tplW;
            cpxf_t *drow = bufZ + (size_t)y * fftW;
            for (int x = 0; x < tplW; ++x) {
                drow[x].im = trow[x];
            }
        }

        if (!fft_2d(bufZ, fftW, fftH, 0)) {
            free(bufZ);
            free(tplZero);
            free(sumI);
            free(sumI2);
            return 0;
        }

        // Unpack F(I) & F(T') in-place and compute F(I) * conj(F(T'))
        for (int u = 0; u < fftH; ++u) {
            int u2 = (u == 0) ? 0 : (fftH - u);
            for (int v = 0; v < fftW; ++v) {
                int v2 = (v == 0) ? 0 : (fftW - v);
                size_t idx1 = (size_t)u * fftW + v;
                size_t idx2 = (size_t)u2 * fftW + v2;
                if (idx1 > idx2) continue;

                cpxf_t z1 = bufZ[idx1];
                cpxf_t z2 = bufZ[idx2];
                float ir1 = 0.5f * (z1.re + z2.re);
                float ii1 = 0.5f * (z1.im - z2.im);
                float tr1 = 0.5f * (z1.im + z2.im);
                float ti1 = 0.5f * (z2.re - z1.re);

                float cr1 = ir1 * tr1 + ii1 * ti1;
                float ci1 = ii1 * tr1 - ir1 * ti1;
                bufZ[idx1].re = cr1;
                bufZ[idx1].im = ci1;
                if (idx1 != idx2) {
                    bufZ[idx2].re = cr1;
                    bufZ[idx2].im = -ci1;
                }
            }
        }

        if (!fft_2d(bufZ, fftW, fftH, 1)) {
            free(bufZ);
            free(tplZero);
            free(sumI);
            free(sumI2);
            return 0;
        }

        for (int y = 0; y < resH; ++y) {
            const cpxf_t *crow = bufZ + (size_t)y * fftW;
            float *orow = outMap + (size_t)y * resW;
            int y0 = y, y1 = y + tplH;
            const uint64_t *r1_y0 = sumI + (size_t)y0 * intW;
            const uint64_t *r1_y1 = sumI + (size_t)y1 * intW;
            const uint64_t *r2_y0 = sumI2 + (size_t)y0 * intW;
            const uint64_t *r2_y1 = sumI2 + (size_t)y1 * intW;

            for (int x = 0; x < resW; ++x) {
                int x0 = x, x1 = x + tplW;
                uint64_t s1 = r1_y1[x1] - r1_y0[x1] - r1_y1[x0] + r1_y0[x0];
                uint64_t s2 = r2_y1[x1] - r2_y0[x1] - r2_y1[x0] + r2_y0[x0];
                double wndVar = (double)s2 - ((double)s1 * (double)s1) * invN;

                float val = 0.0f;
                if (wndVar > 1e-12) {
                    double denom = sqrt(wndVar * tplEnergy);
                    if (denom > 1e-12) {
                        double c = (double)crow[x].re / denom;
                        if (c > 1.0) c = 1.0;
                        else if (c < -1.0) c = -1.0;
                        val = (float)c;
                    }
                }
                orow[x] = val;
            }
        }

        free(bufZ);
    }

    free(tplZero);
    free(sumI);
    free(sumI2);
    return 1;
}

// ==================== JNI Exports ====================

JNIEXPORT jbyteArray JNICALL
Java_hieu9779_automate_core_detection_NativeVision_nativeBitmapToGrayscale(
    JNIEnv *env, jclass clazz, jobject bitmap, jboolean applyNormalization, jboolean applyBlur
) {
    (void)clazz;
    if (!bitmap) return NULL;

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return NULL;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0 || info.height == 0) {
        return NULL;
    }

    int w = (int)info.width;
    int h = (int)info.height;
    size_t count = (size_t)w * (size_t)h;
    if (count / (size_t)w != (size_t)h) return NULL;

    void *pixels = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) {
        return NULL;
    }

    uint8_t *gray = (uint8_t *)malloc(count);
    if (!gray) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return NULL;
    }

    const uint8_t *base = (const uint8_t *)pixels;
    for (int y = 0; y < h; ++y) {
        const uint8_t *row = base + (size_t)y * info.stride;
        uint8_t *grow = gray + (size_t)y * w;
        for (int x = 0; x < w; ++x) {
            uint32_t r = row[x * 4 + 0];
            uint32_t g = row[x * 4 + 1];
            uint32_t b = row[x * 4 + 2];
            grow[x] = (uint8_t)((77u * r + 150u * g + 29u * b + 128u) >> 8);
        }
    }

    AndroidBitmap_unlockPixels(env, bitmap);

    uint8_t *finalBuf = gray;
    if (applyBlur) {
        uint8_t *blurred = (uint8_t *)malloc(count);
        if (blurred) {
            gaussian_blur_3x3(gray, blurred, w, h);
            free(gray);
            finalBuf = blurred;
        }
    }

    if (applyNormalization) {
        normalize_minmax(finalBuf, count);
    }

    jbyteArray result = (*env)->NewByteArray(env, (jsize)count);
    if (result) {
        (*env)->SetByteArrayRegion(env, result, 0, (jsize)count, (const jbyte *)finalBuf);
    }
    free(finalBuf);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_hieu9779_automate_core_detection_NativeVision_nativeResizeGrayscale(
    JNIEnv *env, jclass clazz, jbyteArray srcArr, jint srcW, jint srcH, jint dstW, jint dstH
) {
    (void)clazz;
    if (!srcArr || srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return NULL;
    jsize srcLen = (*env)->GetArrayLength(env, srcArr);
    if ((size_t)srcLen < (size_t)srcW * (size_t)srcH) return NULL;

    size_t dstCount = (size_t)dstW * (size_t)dstH;
    uint8_t *dstBuf = (uint8_t *)malloc(dstCount);
    if (!dstBuf) return NULL;

    jbyte *srcPtr = (*env)->GetByteArrayElements(env, srcArr, NULL);
    if (!srcPtr) {
        free(dstBuf);
        return NULL;
    }

    int ok = resize_bilinear((const uint8_t *)srcPtr, srcW, srcH, dstBuf, dstW, dstH);
    (*env)->ReleaseByteArrayElements(env, srcArr, srcPtr, JNI_ABORT);

    if (!ok) {
        free(dstBuf);
        return NULL;
    }

    jbyteArray result = (*env)->NewByteArray(env, (jsize)dstCount);
    if (result) {
        (*env)->SetByteArrayRegion(env, result, 0, (jsize)dstCount, (const jbyte *)dstBuf);
    }
    free(dstBuf);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_hieu9779_automate_core_detection_NativeVision_nativeMatchTemplateBest(
    JNIEnv *env, jclass clazz,
    jbyteArray srcArr, jint srcW, jint srcH,
    jint roiX, jint roiY, jint roiW, jint roiH,
    jbyteArray tplArr, jint tplW, jint tplH,
    jfloatArray outBest
) {
    (void)clazz;
    if (!srcArr || !tplArr || !outBest) return JNI_FALSE;
    if (roiX < 0 || roiY < 0 || roiW <= 0 || roiH <= 0 ||
        roiX + roiW > srcW || roiY + roiH > srcH ||
        tplW <= 0 || tplH <= 0 || tplW > roiW || tplH > roiH) {
        return JNI_FALSE;
    }
    if ((*env)->GetArrayLength(env, outBest) < 3) return JNI_FALSE;
    if ((size_t)(*env)->GetArrayLength(env, srcArr) < (size_t)srcW * (size_t)srcH) return JNI_FALSE;
    if ((size_t)(*env)->GetArrayLength(env, tplArr) < (size_t)tplW * (size_t)tplH) return JNI_FALSE;

    int resW = roiW - tplW + 1;
    int resH = roiH - tplH + 1;
    float *resMap = (float *)malloc((size_t)resW * (size_t)resH * sizeof(float));
    if (!resMap) return JNI_FALSE;

    jbyte *srcPtr = (*env)->GetByteArrayElements(env, srcArr, NULL);
    jbyte *tplPtr = (*env)->GetByteArrayElements(env, tplArr, NULL);
    if (!srcPtr || !tplPtr) {
        if (srcPtr) (*env)->ReleaseByteArrayElements(env, srcArr, srcPtr, JNI_ABORT);
        if (tplPtr) (*env)->ReleaseByteArrayElements(env, tplArr, tplPtr, JNI_ABORT);
        free(resMap);
        return JNI_FALSE;
    }

    int ok = compute_ccoeff_normed(
        (const uint8_t *)srcPtr, srcW, roiX, roiY, roiW, roiH,
        (const uint8_t *)tplPtr, tplW, tplH, resMap
    );

    (*env)->ReleaseByteArrayElements(env, srcArr, srcPtr, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, tplArr, tplPtr, JNI_ABORT);

    if (!ok) {
        free(resMap);
        return JNI_FALSE;
    }

    float bestVal = -2.0f;
    int bestX = 0, bestY = 0;
    for (int y = 0; y < resH; ++y) {
        const float *row = resMap + (size_t)y * resW;
        for (int x = 0; x < resW; ++x) {
            if (row[x] > bestVal) {
                bestVal = row[x];
                bestX = x;
                bestY = y;
            }
        }
    }
    free(resMap);

    jfloat out[3] = { bestVal, (jfloat)bestX, (jfloat)bestY };
    (*env)->SetFloatArrayRegion(env, outBest, 0, 3, out);
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_hieu9779_automate_core_detection_NativeVision_nativeMatchTemplateAll(
    JNIEnv *env, jclass clazz,
    jbyteArray srcArr, jint srcW, jint srcH,
    jint roiX, jint roiY, jint roiW, jint roiH,
    jbyteArray tplArr, jint tplW, jint tplH,
    jfloat threshold, jint maxResults,
    jint blankRadiusX, jint blankRadiusY,
    jfloatArray outMatches
) {
    (void)clazz;
    if (!srcArr || !tplArr || !outMatches || maxResults <= 0) return 0;
    if (roiX < 0 || roiY < 0 || roiW <= 0 || roiH <= 0 ||
        roiX + roiW > srcW || roiY + roiH > srcH ||
        tplW <= 0 || tplH <= 0 || tplW > roiW || tplH > roiH) {
        return 0;
    }
    if ((*env)->GetArrayLength(env, outMatches) < maxResults * 3) return 0;
    if ((size_t)(*env)->GetArrayLength(env, srcArr) < (size_t)srcW * (size_t)srcH) return 0;
    if ((size_t)(*env)->GetArrayLength(env, tplArr) < (size_t)tplW * (size_t)tplH) return 0;

    int resW = roiW - tplW + 1;
    int resH = roiH - tplH + 1;
    float *resMap = (float *)malloc((size_t)resW * (size_t)resH * sizeof(float));
    if (!resMap) return 0;

    jbyte *srcPtr = (*env)->GetByteArrayElements(env, srcArr, NULL);
    jbyte *tplPtr = (*env)->GetByteArrayElements(env, tplArr, NULL);
    if (!srcPtr || !tplPtr) {
        if (srcPtr) (*env)->ReleaseByteArrayElements(env, srcArr, srcPtr, JNI_ABORT);
        if (tplPtr) (*env)->ReleaseByteArrayElements(env, tplArr, tplPtr, JNI_ABORT);
        free(resMap);
        return 0;
    }

    int ok = compute_ccoeff_normed(
        (const uint8_t *)srcPtr, srcW, roiX, roiY, roiW, roiH,
        (const uint8_t *)tplPtr, tplW, tplH, resMap
    );

    (*env)->ReleaseByteArrayElements(env, srcArr, srcPtr, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, tplArr, tplPtr, JNI_ABORT);

    if (!ok) {
        free(resMap);
        return 0;
    }

    jfloat *matchesBuf = (jfloat *)malloc((size_t)maxResults * 3 * sizeof(jfloat));
    if (!matchesBuf) {
        free(resMap);
        return 0;
    }

    int foundCount = 0;
    for (int i = 0; i < maxResults; ++i) {
        float bestVal = -2.0f;
        int bestX = 0, bestY = 0;
        for (int y = 0; y < resH; ++y) {
            const float *row = resMap + (size_t)y * resW;
            for (int x = 0; x < resW; ++x) {
                if (row[x] > bestVal) {
                    bestVal = row[x];
                    bestX = x;
                    bestY = y;
                }
            }
        }

        if (bestVal < threshold) break;

        matchesBuf[foundCount * 3 + 0] = bestVal;
        matchesBuf[foundCount * 3 + 1] = (jfloat)bestX;
        matchesBuf[foundCount * 3 + 2] = (jfloat)bestY;
        foundCount++;

        int bx1 = bestX - blankRadiusX;
        int by1 = bestY - blankRadiusY;
        int bx2 = bestX + blankRadiusX;
        int by2 = bestY + blankRadiusY;
        if (bx1 < 0) bx1 = 0;
        if (by1 < 0) by1 = 0;
        if (bx2 >= resW) bx2 = resW - 1;
        if (by2 >= resH) by2 = resH - 1;

        for (int by = by1; by <= by2; ++by) {
            float *row = resMap + (size_t)by * resW;
            for (int bx = bx1; bx <= bx2; ++bx) {
                row[bx] = -2.0f;
            }
        }
    }

    if (foundCount > 0) {
        (*env)->SetFloatArrayRegion(env, outMatches, 0, foundCount * 3, matchesBuf);
    }

    free(matchesBuf);
    free(resMap);
    return foundCount;
}
