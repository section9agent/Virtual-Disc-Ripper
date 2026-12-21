/*
 * Virtual Disc Ripper native glue: libFLAC (encode/decode), LAME (MP3), libchdr (CHD images).
 * Java side: com.section9agent.vdr.engine.NativeLib
 */
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <stdint.h>

#include "FLAC/stream_encoder.h"
#include "FLAC/stream_decoder.h"
#include "FLAC/metadata.h"
#include "lame.h"
#include "libchdr/chd.h"
#include "libvgmstream.h"

#define JFN(name) Java_com_section9agent_vdr_engine_NativeLib_##name

/* Opens a FILE* from a file descriptor (Android SAF) or a path (desktop tests). */
static FILE *open_stream(JNIEnv *env, jint fd, jstring path, const char *mode) {
    if (fd >= 0) {
        int d = dup(fd);
        if (d < 0) return NULL;
        FILE *f = fdopen(d, mode);
        if (!f) close(d);
        return f;
    }
    if (!path) return NULL;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    FILE *f = fopen(p, mode);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return f;
}

/* ============================== FLAC encoder ============================== */

typedef struct {
    FLAC__StreamEncoder *enc;
    FLAC__StreamMetadata *meta[3];
    int nmeta;
    FLAC__int32 *buf;
    size_t bufFrames;
} FlacEnc;

JNIEXPORT jlong JNICALL JFN(flacOpen)(JNIEnv *env, jclass cls, jint fd, jstring path, jint level,
                                      jlong totalSamples, jobjectArray comments, jbyteArray picture,
                                      jstring pictureMime, jint picWidth, jint picHeight) {
    FlacEnc *h = (FlacEnc *) calloc(1, sizeof(FlacEnc));
    if (!h) return 0;
    h->enc = FLAC__stream_encoder_new();
    if (!h->enc) { free(h); return 0; }
    FLAC__stream_encoder_set_channels(h->enc, 2);
    FLAC__stream_encoder_set_bits_per_sample(h->enc, 16);
    FLAC__stream_encoder_set_sample_rate(h->enc, 44100);
    FLAC__stream_encoder_set_compression_level(h->enc, (unsigned) (level < 0 ? 5 : (level > 8 ? 8 : level)));
    FLAC__stream_encoder_set_verify(h->enc, true);
    if (totalSamples > 0) FLAC__stream_encoder_set_total_samples_estimate(h->enc, (FLAC__uint64) totalSamples);

    /* Vorbis comments: "FIELD=value" strings */
    FLAC__StreamMetadata *vc = FLAC__metadata_object_new(FLAC__METADATA_TYPE_VORBIS_COMMENT);
    if (vc && comments) {
        jsize n = (*env)->GetArrayLength(env, comments);
        for (jsize i = 0; i < n; i++) {
            jstring s = (jstring) (*env)->GetObjectArrayElement(env, comments, i);
            if (!s) continue;
            const char *c = (*env)->GetStringUTFChars(env, s, NULL);
            FLAC__StreamMetadata_VorbisComment_Entry e;
            e.entry = (FLAC__byte *) c;
            e.length = (FLAC__uint32) strlen(c);
            FLAC__metadata_object_vorbiscomment_append_comment(vc, e, true);
            (*env)->ReleaseStringUTFChars(env, s, c);
            (*env)->DeleteLocalRef(env, s);
        }
    }
    if (vc) h->meta[h->nmeta++] = vc;

    if (picture) {
        jsize plen = (*env)->GetArrayLength(env, picture);
        FLAC__StreamMetadata *pic = FLAC__metadata_object_new(FLAC__METADATA_TYPE_PICTURE);
        if (pic && plen > 0) {
            jbyte *pb = (*env)->GetByteArrayElements(env, picture, NULL);
            const char *mime = pictureMime ? (*env)->GetStringUTFChars(env, pictureMime, NULL) : NULL;
            pic->data.picture.type = FLAC__STREAM_METADATA_PICTURE_TYPE_FRONT_COVER;
            FLAC__metadata_object_picture_set_mime_type(pic, (char *) (mime ? mime : "image/jpeg"), true);
            FLAC__metadata_object_picture_set_description(pic, (FLAC__byte *) "", true);
            pic->data.picture.width = (FLAC__uint32) picWidth;
            pic->data.picture.height = (FLAC__uint32) picHeight;
            pic->data.picture.depth = 24;
            FLAC__metadata_object_picture_set_data(pic, (FLAC__byte *) pb, (FLAC__uint32) plen, true);
            (*env)->ReleaseByteArrayElements(env, picture, pb, JNI_ABORT);
            if (mime) (*env)->ReleaseStringUTFChars(env, pictureMime, mime);
            h->meta[h->nmeta++] = pic;
        }
    }
    FLAC__StreamMetadata *pad = FLAC__metadata_object_new(FLAC__METADATA_TYPE_PADDING);
    if (pad) { pad->length = 4096; h->meta[h->nmeta++] = pad; }
    FLAC__stream_encoder_set_metadata(h->enc, h->meta, (unsigned) h->nmeta);

    FILE *f = open_stream(env, fd, path, "w+b");
    if (!f) goto fail;
    if (FLAC__stream_encoder_init_FILE(h->enc, f, NULL, NULL) != FLAC__STREAM_ENCODER_INIT_STATUS_OK) {
        fclose(f);
        goto fail;
    }
    return (jlong) (intptr_t) h;
fail:
    FLAC__stream_encoder_delete(h->enc);
    for (int i = 0; i < h->nmeta; i++) FLAC__metadata_object_delete(h->meta[i]);
    free(h);
    return 0;
}

JNIEXPORT jboolean JNICALL JFN(flacWrite)(JNIEnv *env, jclass cls, jlong handle, jbyteArray pcm, jint off, jint len) {
    FlacEnc *h = (FlacEnc *) (intptr_t) handle;
    if (!h) return JNI_FALSE;
    size_t frames = (size_t) len / 4;
    if (frames == 0) return JNI_TRUE;
    if (h->bufFrames < frames) {
        free(h->buf);
        h->buf = (FLAC__int32 *) malloc(frames * 2 * sizeof(FLAC__int32));
        if (!h->buf) { h->bufFrames = 0; return JNI_FALSE; }
        h->bufFrames = frames;
    }
    jbyte *b = (*env)->GetByteArrayElements(env, pcm, NULL);
    const uint8_t *p = (const uint8_t *) b + off;
    for (size_t i = 0; i < frames * 2; i++)
        h->buf[i] = (FLAC__int32) (int16_t) (p[2 * i] | (p[2 * i + 1] << 8));
    (*env)->ReleaseByteArrayElements(env, pcm, b, JNI_ABORT);
    return FLAC__stream_encoder_process_interleaved(h->enc, h->buf, (unsigned) frames) ? JNI_TRUE : JNI_FALSE;
}

/* Returns 0 on success, otherwise the encoder state (verify mismatch etc.). */
JNIEXPORT jint JNICALL JFN(flacClose)(JNIEnv *env, jclass cls, jlong handle) {
    FlacEnc *h = (FlacEnc *) (intptr_t) handle;
    if (!h) return -1;
    FLAC__bool ok = FLAC__stream_encoder_finish(h->enc);
    int state = (int) FLAC__stream_encoder_get_state(h->enc);
    FLAC__stream_encoder_delete(h->enc);
    for (int i = 0; i < h->nmeta; i++) FLAC__metadata_object_delete(h->meta[i]);
    free(h->buf);
    free(h);
    return ok ? 0 : (state == 0 ? -2 : state);
}

/* ============================== FLAC decoder (cue + flac images) ============================== */

typedef struct {
    FILE *out;
    int bad;
    unsigned bps;
    long long samples;
} FlacDec;

static FLAC__StreamDecoderWriteStatus dec_write(const FLAC__StreamDecoder *d, const FLAC__Frame *frame,
                                                const FLAC__int32 *const buffer[], void *cd) {
    FlacDec *s = (FlacDec *) cd;
    unsigned ch = frame->header.channels, bps = frame->header.bits_per_sample, n = frame->header.blocksize;
    if (frame->header.sample_rate != 44100 || ch < 1 || ch > 2) { s->bad = 1; return FLAC__STREAM_DECODER_WRITE_STATUS_ABORT; }
    uint8_t tmp[4096 * 4];
    unsigned done = 0;
    while (done < n) {
        unsigned k = n - done;
        if (k > 4096) k = 4096;
        for (unsigned i = 0; i < k; i++) {
            for (unsigned c = 0; c < 2; c++) {
                FLAC__int32 v = buffer[ch == 1 ? 0 : c][done + i];
                if (bps > 16) v >>= (bps - 16);
                else if (bps < 16) v <<= (16 - bps);
                int16_t sv = (int16_t) v;
                tmp[i * 4 + c * 2] = (uint8_t) (sv & 0xFF);
                tmp[i * 4 + c * 2 + 1] = (uint8_t) ((sv >> 8) & 0xFF);
            }
        }
        if (fwrite(tmp, 4, k, s->out) != k) { s->bad = 2; return FLAC__STREAM_DECODER_WRITE_STATUS_ABORT; }
        done += k;
    }
    s->samples += n;
    return FLAC__STREAM_DECODER_WRITE_STATUS_CONTINUE;
}

static void dec_error(const FLAC__StreamDecoder *d, FLAC__StreamDecoderErrorStatus st, void *cd) {
    (void) d; (void) st;
    ((FlacDec *) cd)->bad = 3;
}

/* Decodes FLAC to raw 16-bit stereo LE. Returns sample frames written, or a negative error code. */
JNIEXPORT jlong JNICALL JFN(flacDecode)(JNIEnv *env, jclass cls, jint inFd, jstring inPath, jint outFd, jstring outPath) {
    FILE *in = open_stream(env, inFd, inPath, "rb");
    if (!in) return -10;
    FILE *out = open_stream(env, outFd, outPath, "wb");
    if (!out) { fclose(in); return -11; }
    FlacDec s = {out, 0, 16, 0};
    FLAC__StreamDecoder *d = FLAC__stream_decoder_new();
    FLAC__stream_decoder_set_md5_checking(d, false);
    if (FLAC__stream_decoder_init_FILE(d, in, dec_write, NULL, dec_error, &s) != FLAC__STREAM_DECODER_INIT_STATUS_OK) {
        FLAC__stream_decoder_delete(d);
        fclose(in);
        fclose(out);
        return -12;
    }
    FLAC__bool ok = FLAC__stream_decoder_process_until_end_of_stream(d);
    FLAC__stream_decoder_finish(d); /* closes 'in' */
    FLAC__stream_decoder_delete(d);
    fclose(out);
    if (s.bad == 1) return -2;
    if (!ok || s.bad) return -3;
    return (jlong) s.samples;
}

/* ============================== LAME MP3 encoder ============================== */

typedef struct {
    lame_global_flags *gf;
    unsigned char *mp3;
    int mp3Size;
    short *l, *r;
    int pcmCap;
} LameEnc;

/* bitrate: CBR kbps when vbrQuality < 0; vbrQuality 0..9 = VBR V0..V9. quality: 0 (best) .. 9 */
JNIEXPORT jlong JNICALL JFN(lameOpen)(JNIEnv *env, jclass cls, jint bitrate, jint vbrQuality, jint quality) {
    LameEnc *h = (LameEnc *) calloc(1, sizeof(LameEnc));
    if (!h) return 0;
    h->gf = lame_init();
    if (!h->gf) { free(h); return 0; }
    lame_set_in_samplerate(h->gf, 44100);
    lame_set_out_samplerate(h->gf, 44100);
    lame_set_num_channels(h->gf, 2);
    lame_set_mode(h->gf, JOINT_STEREO);
    lame_set_quality(h->gf, quality < 0 ? 2 : quality);
    lame_set_write_id3tag_automatic(h->gf, 0);
    lame_set_bWriteVbrTag(h->gf, 1);
    if (vbrQuality >= 0) {
        lame_set_VBR(h->gf, vbr_default);
        lame_set_VBR_q(h->gf, vbrQuality);
    } else {
        lame_set_VBR(h->gf, vbr_off);
        lame_set_brate(h->gf, bitrate <= 0 ? 320 : bitrate);
    }
    if (lame_init_params(h->gf) < 0) {
        lame_close(h->gf);
        free(h);
        return 0;
    }
    return (jlong) (intptr_t) h;
}

static jbyteArray lame_out(JNIEnv *env, LameEnc *h, int n) {
    if (n < 0) return NULL;
    jbyteArray a = (*env)->NewByteArray(env, n);
    if (a && n > 0) (*env)->SetByteArrayRegion(env, a, 0, n, (const jbyte *) h->mp3);
    return a;
}

JNIEXPORT jbyteArray JNICALL JFN(lameEncode)(JNIEnv *env, jclass cls, jlong handle, jbyteArray pcm, jint off, jint len) {
    LameEnc *h = (LameEnc *) (intptr_t) handle;
    if (!h) return NULL;
    int frames = len / 4;
    if (frames > h->pcmCap) {
        free(h->l); free(h->r);
        h->l = (short *) malloc(sizeof(short) * frames);
        h->r = (short *) malloc(sizeof(short) * frames);
        h->pcmCap = frames;
    }
    int need = (int) (1.25 * frames) + 7200;
    if (need > h->mp3Size) {
        free(h->mp3);
        h->mp3 = (unsigned char *) malloc((size_t) need);
        h->mp3Size = need;
    }
    jbyte *b = (*env)->GetByteArrayElements(env, pcm, NULL);
    const uint8_t *p = (const uint8_t *) b + off;
    for (int i = 0; i < frames; i++) {
        h->l[i] = (short) (p[4 * i] | (p[4 * i + 1] << 8));
        h->r[i] = (short) (p[4 * i + 2] | (p[4 * i + 3] << 8));
    }
    (*env)->ReleaseByteArrayElements(env, pcm, b, JNI_ABORT);
    int n = lame_encode_buffer(h->gf, h->l, h->r, frames, h->mp3, h->mp3Size);
    return lame_out(env, h, n);
}

JNIEXPORT jbyteArray JNICALL JFN(lameFlush)(JNIEnv *env, jclass cls, jlong handle) {
    LameEnc *h = (LameEnc *) (intptr_t) handle;
    if (!h) return NULL;
    if (h->mp3Size < 7200) {
        free(h->mp3);
        h->mp3 = (unsigned char *) malloc(7200);
        h->mp3Size = 7200;
    }
    int n = lame_encode_flush(h->gf, h->mp3, h->mp3Size);
    return lame_out(env, h, n);
}

/* The Xing/LAME info frame, to be written over the first frame of the stream after encoding. */
JNIEXPORT jbyteArray JNICALL JFN(lameTag)(JNIEnv *env, jclass cls, jlong handle) {
    LameEnc *h = (LameEnc *) (intptr_t) handle;
    if (!h) return NULL;
    unsigned char buf[2880];
    size_t n = lame_get_lametag_frame(h->gf, buf, sizeof(buf));
    if (n == 0 || n > sizeof(buf)) return NULL;
    jbyteArray a = (*env)->NewByteArray(env, (jsize) n);
    (*env)->SetByteArrayRegion(env, a, 0, (jsize) n, (const jbyte *) buf);
    return a;
}

JNIEXPORT void JNICALL JFN(lameClose)(JNIEnv *env, jclass cls, jlong handle) {
    LameEnc *h = (LameEnc *) (intptr_t) handle;
    if (!h) return;
    lame_close(h->gf);
    free(h->mp3); free(h->l); free(h->r);
    free(h);
}

JNIEXPORT jstring JNICALL JFN(lameVersion)(JNIEnv *env, jclass cls) {
    return (*env)->NewStringUTF(env, get_lame_version());
}

/* ============================== CHD ============================== */

typedef struct { chd_file *chd; FILE *f; } ChdH;

/* Returns a handle, or a value <= 0: 0 = can't open file, -(err+1) = libchdr error. */
JNIEXPORT jlong JNICALL JFN(chdOpen)(JNIEnv *env, jclass cls, jint fd, jstring path) {
    FILE *f = open_stream(env, fd, path, "rb");
    if (!f) return 0;
    chd_file *chd = NULL;
    chd_error err = chd_open_file(f, CHD_OPEN_READ, NULL, &chd);
    if (err != CHDERR_NONE || !chd) {
        fclose(f);
        return -(jlong) err - 1;
    }
    ChdH *h = (ChdH *) malloc(sizeof(ChdH));
    h->chd = chd;
    h->f = f;
    return (jlong) (intptr_t) h;
}

JNIEXPORT jstring JNICALL JFN(chdErrorString)(JNIEnv *env, jclass cls, jint err) {
    return (*env)->NewStringUTF(env, chd_error_string((chd_error) err));
}

/* {hunkBytes, unitBytes, totalHunks, version} */
JNIEXPORT jlongArray JNICALL JFN(chdInfo)(JNIEnv *env, jclass cls, jlong handle) {
    ChdH *h = (ChdH *) (intptr_t) handle;
    const chd_header *hd = chd_get_header(h->chd);
    jlong v[4] = {hd->hunkbytes, hd->unitbytes, hd->totalhunks, hd->version};
    jlongArray a = (*env)->NewLongArray(env, 4);
    (*env)->SetLongArrayRegion(env, a, 0, 4, v);
    return a;
}

JNIEXPORT jstring JNICALL JFN(chdMetadata)(JNIEnv *env, jclass cls, jlong handle, jint tag, jint index) {
    ChdH *h = (ChdH *) (intptr_t) handle;
    char buf[512];
    uint32_t len = 0, rtag = 0;
    uint8_t flags = 0;
    memset(buf, 0, sizeof(buf));
    if (chd_get_metadata(h->chd, (uint32_t) tag, (uint32_t) index, buf, sizeof(buf) - 1, &len, &rtag, &flags) != CHDERR_NONE)
        return NULL;
    buf[sizeof(buf) - 1] = 0;
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jint JNICALL JFN(chdRead)(JNIEnv *env, jclass cls, jlong handle, jint hunk, jbyteArray out) {
    ChdH *h = (ChdH *) (intptr_t) handle;
    jbyte *b = (*env)->GetByteArrayElements(env, out, NULL);
    chd_error err = chd_read(h->chd, (uint32_t) hunk, b);
    (*env)->ReleaseByteArrayElements(env, out, b, 0);
    return (jint) err;
}

JNIEXPORT void JNICALL JFN(chdClose)(JNIEnv *env, jclass cls, jlong handle) {
    ChdH *h = (ChdH *) (intptr_t) handle;
    if (!h) return;
    chd_close(h->chd);
    fclose(h->f);
    free(h);
}

/* ============================== vgmstream (game audio preview) ============================== */

/* Opens a game audio file. Returns a handle or 0 when vgmstream doesn't recognise it. */
JNIEXPORT jlong JNICALL JFN(vgmOpen)(JNIEnv *env, jclass cls, jstring path, jint subsong) {
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    libstreamfile_t *sf = libstreamfile_open_from_stdio(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (!sf) return 0;
    libvgmstream_config_t cfg;
    memset(&cfg, 0, sizeof(cfg));
    cfg.loop_count = 1.0;          /* play loops once, then fade like a music player */
    cfg.fade_time = 4.0;
    cfg.auto_downmix_channels = 2;
    cfg.force_sfmt = LIBVGMSTREAM_SFMT_PCM16;
    libvgmstream_t *lib = libvgmstream_create(sf, subsong, &cfg);
    libstreamfile_close(sf);
    return (jlong) (intptr_t) lib;
}

/* {sampleRate, channels, playSamples, subsongIndex, subsongCount} */
JNIEXPORT jlongArray JNICALL JFN(vgmInfo)(JNIEnv *env, jclass cls, jlong h) {
    libvgmstream_t *lib = (libvgmstream_t *) (intptr_t) h;
    const libvgmstream_format_t *f = lib->format;
    jlong v[5] = {f->sample_rate, f->channels, f->play_samples, f->subsong_index, f->subsong_count};
    jlongArray a = (*env)->NewLongArray(env, 5);
    (*env)->SetLongArrayRegion(env, a, 0, 5, v);
    return a;
}

JNIEXPORT jstring JNICALL JFN(vgmDescribe)(JNIEnv *env, jclass cls, jlong h) {
    libvgmstream_t *lib = (libvgmstream_t *) (intptr_t) h;
    const libvgmstream_format_t *f = lib->format;
    char buf[640];
    snprintf(buf, sizeof(buf), "%s|%s|%s", f->meta_name, f->codec_name, f->stream_name);
    return (*env)->NewStringUTF(env, buf);
}

/* Fills buf with up to frames stereo/mono 16-bit frames. Returns frames written (0 = finished, <0 = error). */
JNIEXPORT jint JNICALL JFN(vgmFill)(JNIEnv *env, jclass cls, jlong h, jshortArray buf, jint frames) {
    libvgmstream_t *lib = (libvgmstream_t *) (intptr_t) h;
    if (lib->decoder->done) return 0;
    jshort *b = (*env)->GetShortArrayElements(env, buf, NULL);
    int r = libvgmstream_fill(lib, b, frames);
    (*env)->ReleaseShortArrayElements(env, buf, b, 0);
    if (r < 0) return r;
    return lib->decoder->buf_samples > 0 ? lib->decoder->buf_samples : (lib->decoder->done ? 0 : frames);
}

JNIEXPORT void JNICALL JFN(vgmClose)(JNIEnv *env, jclass cls, jlong h) {
    libvgmstream_t *lib = (libvgmstream_t *) (intptr_t) h;
    if (lib) libvgmstream_free(lib);
}
