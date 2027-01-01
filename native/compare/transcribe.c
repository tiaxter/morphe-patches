// Transcribes Italian audio with tinyasr on a computer, for compare.py: transcribe <model> <vad> <file.f32>...
// Writes a line for each file: its name, the words as JSON arrays and the seconds it took.
#include <stdio.h>
#include <time.h>

#include "tinyasr.h"

static double now(void) {
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC, &time);
    return time.tv_sec + time.tv_nsec / 1e9;
}

static void drain(tinyasr_file *file) {
    const char *words;
    while ((words = tinyasr_file_next(file)) != NULL) printf("%s ", words);
}

int main(int count, char **arguments) {
    char error[512] = "";
    tinyasr_models *models = tinyasr_load_file(arguments[1], arguments[2], error, sizeof error);
    if (models == NULL) {
        fprintf(stderr, "%s\n", error);
        return 1;
    }
    tinyasr_set_threads(models, 4);
    for (int i = 3; i < count; i++) {
        FILE *input = fopen(arguments[i], "rb");
        if (input == NULL) return 1;
        printf("%s\t", arguments[i]);
        const double start = now();
        tinyasr_file *file = tinyasr_file_new(models, "it", 0, error, sizeof error);
        if (file == NULL) {
            fprintf(stderr, "%s\n", error);
            return 1;
        }
        // In pieces, like the decoder of Android
        float audio[4096];
        size_t size;
        while ((size = fread(audio, sizeof(float), 4096, input)) > 0) {
            tinyasr_file_push(file, audio, size);
            drain(file);
        }
        tinyasr_file_finish(file);
        drain(file);
        tinyasr_file_free(file);
        fclose(input);
        printf("\t%.3f\n", now() - start);
    }
    tinyasr_free(models);
    return 0;
}
