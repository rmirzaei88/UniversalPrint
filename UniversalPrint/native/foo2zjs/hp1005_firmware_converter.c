#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/*
 * ARM2HPDL envelope conversion, adapted from OpenPrinting/foo2zjs arm2hpdl.c.
 * Copyright (C) Rick Richardson. Distributed under GPL-2.0-or-later.
 * The input is the original HP LaserJet 1005 sihp1005.img; the caller verifies
 * its known size and SHA-256 before this function is reached.
 */
static int write_all(FILE *fp, const unsigned char *data, size_t length) {
    return fwrite(data, 1, length, fp) == length ? 0 : -1;
}

static int convert_hp1005_img(const char *input_path, const char *output_path) {
    FILE *in = NULL;
    FILE *out = NULL;
    unsigned char *image = NULL;
    long file_size;
    int result = -1;

    in = fopen(input_path, "rb");
    if (in == NULL) return -20;
    if (fseek(in, 0, SEEK_END) != 0) { result = -21; goto done; }
    file_size = ftell(in);
    if (file_size != 116892L) { result = -22; goto done; }
    if (fseek(in, 0, SEEK_SET) != 0) { result = -23; goto done; }

    image = (unsigned char *) malloc((size_t) file_size);
    if (image == NULL) { result = -24; goto done; }
    if (fread(image, 1, (size_t) file_size, in) != (size_t) file_size) {
        result = -25; goto done;
    }
    if (memcmp(image, "\x7f" "ELF", 4) != 0) { result = -26; goto done; }

    /* Exact 17-byte HP file header used by upstream arm2hpdl for ELF images. */
    unsigned char file_header[17] = {
        0xbe, 0xef, 'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H',
        0, 0, 0, 0, 0, 0, 0
    };
    unsigned char section_header[12] = {
        0xc0, 0xde, 'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 0, 0
    };
    const uint32_t hp_size = (uint32_t) file_size + 12u + 4u;
    file_header[10] = (unsigned char) (hp_size >> 24);
    file_header[11] = (unsigned char) (hp_size >> 16);
    file_header[12] = (unsigned char) (hp_size >> 8);
    file_header[13] = (unsigned char) hp_size;

    uint64_t sum = 0;
    for (size_t i = 0; i < sizeof(section_header); i += 2) {
        sum += (uint32_t) section_header[i] | ((uint32_t) section_header[i + 1] << 8);
    }
    for (long i = 0; i < file_size; i += 2) {
        sum += (uint32_t) image[i] | ((uint32_t) image[i + 1] << 8);
    }
    while ((sum >> 16) != 0) sum = (sum & 0xffffu) + (sum >> 16);
    const uint16_t checksum = (uint16_t) (~sum);

    out = fopen(output_path, "wb");
    if (out == NULL) { result = -27; goto done; }
    if (write_all(out, file_header, sizeof(file_header)) != 0 ||
        write_all(out, section_header, sizeof(section_header)) != 0 ||
        write_all(out, image, (size_t) file_size) != 0) {
        result = -28; goto done;
    }
    const unsigned char trailer[4] = {
        0xff, 0xff, (unsigned char) checksum, (unsigned char) (checksum >> 8)
    };
    if (write_all(out, trailer, sizeof(trailer)) != 0 || fflush(out) != 0) {
        result = -29; goto done;
    }
    result = 0;

done:
    if (out != NULL) {
        if (fclose(out) != 0 && result == 0) result = -30;
    }
    if (in != NULL) fclose(in);
    free(image);
    if (result != 0) remove(output_path);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_universalprint_app_Hp1005FirmwareConverter_nativeConvert(
        JNIEnv *env, jobject thiz, jstring input_path, jstring output_path) {
    (void) thiz;
    if (input_path == NULL || output_path == NULL) return -10;
    const char *input = (*env)->GetStringUTFChars(env, input_path, NULL);
    const char *output = (*env)->GetStringUTFChars(env, output_path, NULL);
    if (input == NULL || output == NULL) {
        if (input != NULL) (*env)->ReleaseStringUTFChars(env, input_path, input);
        if (output != NULL) (*env)->ReleaseStringUTFChars(env, output_path, output);
        return -11;
    }
    const int result = convert_hp1005_img(input, output);
    (*env)->ReleaseStringUTFChars(env, input_path, input);
    (*env)->ReleaseStringUTFChars(env, output_path, output);
    return result;
}
