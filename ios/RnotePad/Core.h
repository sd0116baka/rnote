#ifndef RNOTE_IOS_CORE_H
#define RNOTE_IOS_CORE_H
#include <stddef.h>
#include <stdint.h>
#include <stdbool.h>
#include <os/proc.h>
char *rnote_build_path(const char *input, int mode);
char *rnote_build_shape_json(const char *input);
uint8_t *rnote_svg_pdf(const uint8_t *input, size_t len, size_t *out_len);
char *rnote_model_path(const char *input);
char *rnote_compose_json(const char *input);
void rnote_string_free(char *value);
uint8_t *rnote_svg_png(const uint8_t *input, size_t len, uint32_t max_dimension, size_t *out_len);
bool rnote_svg_size(const uint8_t *input, size_t len, double *width, double *height);
char *rnote_pdf_pages(const uint8_t *input, size_t len);
void rnote_bytes_free(uint8_t *data, size_t len);
typedef struct RnoteSpatialIndex RnoteSpatialIndex;
typedef struct { double x0, y0, x1, y1; int64_t layer; } RnoteSpatialEntry;
RnoteSpatialIndex *rnote_index_new(const RnoteSpatialEntry *entries, size_t count);
void rnote_index_add(RnoteSpatialIndex *index, RnoteSpatialEntry entry);
size_t *rnote_index_query(const RnoteSpatialIndex *index, RnoteSpatialEntry area, bool all, size_t *len);
void rnote_index_results_free(size_t *keys, size_t len);
void rnote_index_free(RnoteSpatialIndex *index);
typedef bool (*RnoteFetchComponent)(void *snapshot, size_t index, bool chrono, void *sink);
bool rnote_write_archive(const char *path, const uint8_t *meta, size_t len, size_t count, void *snapshot, RnoteFetchComponent fetch);
void rnote_archive_bytes(void *sink, const uint8_t *bytes, size_t len);
typedef struct RnoteLivePen RnoteLivePen;
typedef struct { double x, y, pressure, time; } RnoteSample;
RnoteLivePen *rnote_live_new(RnoteSample first, int mode, const char *style);
char *rnote_live_push(RnoteLivePen *pen, const RnoteSample *samples, size_t count);
char *rnote_live_finish(RnoteLivePen *pen);
void rnote_live_free(RnoteLivePen *pen);
#endif
