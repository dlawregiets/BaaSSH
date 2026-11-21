#include <jni.h>
#include <android/keycodes.h>
#include <android/log.h>
#include <ghostty/vt.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#define STB_IMAGE_IMPLEMENTATION
#include "stb_image.h"

#define LOG_TAG "BaasshTerminal"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define FRAME_MAGIC 0x53485554u
#define FRAME_VERSION 1
#define HEADER_INTS 12
#define CELL_INTS 6
#define IMAGE_INTS 15
#define MAX_IMAGES 64
#define TEXT_POOL_BYTES (512 * 1024)
#define MAX_IMAGE_DIM 4096
#define MAX_IMAGE_BYTES (32u * 1024u * 1024u)

typedef struct {
  uint32_t text_off;
  uint32_t text_len;
  uint32_t fg;
  uint32_t bg;
  uint32_t style;
  uint32_t width;
} FrameCell;

typedef struct {
  uint32_t image_id;
  uint32_t generation_lo;
  uint32_t generation_hi;
  int32_t layer;
  int32_t z;
  int32_t col;
  int32_t row;
  uint32_t offset_x;
  uint32_t offset_y;
  uint32_t width;
  uint32_t height;
  uint32_t source_x;
  uint32_t source_y;
  uint32_t source_width;
  uint32_t source_height;
} FrameImage;

typedef struct {
  GhosttyTerminal terminal;
  GhosttyKeyEncoder encoder;
  GhosttyMouseEncoder mouse;
  GhosttyRenderState render;
  GhosttyRenderStateRowIterator rows;
  GhosttyRenderStateRowCells cells;
  GhosttyRenderStateImageIterator images;
  uint8_t pending_writes[8192];
  size_t pending_len;
  int32_t sel_anchor_row;
  int32_t sel_anchor_col;
  uint16_t cols;
  uint16_t rows_count;
  uint32_t cell_w;
  uint32_t cell_h;
} TerminalHandle;

static uint32_t rgb_argb(GhosttyColorRgb c) {
  return 0xff000000u | ((uint32_t)c.r << 16) | ((uint32_t)c.g << 8) | c.b;
}


static bool decode_png(void *userdata,
                       const GhosttyAllocator *allocator,
                       const uint8_t *data,
                       size_t data_len,
                       GhosttySysImage *out) {
  (void)userdata;
  if (!data || data_len == 0 || data_len > MAX_IMAGE_BYTES) return false;

  int width = 0;
  int height = 0;
  int channels = 0;
  unsigned char *decoded = stbi_load_from_memory(data, (int)data_len,
                                                 &width, &height, &channels, 4);
  if (!decoded) return false;
  if (width <= 0 || height <= 0 || width > MAX_IMAGE_DIM || height > MAX_IMAGE_DIM) {
    stbi_image_free(decoded);
    return false;
  }

  size_t len = (size_t)width * (size_t)height * 4u;
  uint8_t *pixels = ghostty_alloc(allocator, len);
  if (!pixels) {
    stbi_image_free(decoded);
    return false;
  }
  memcpy(pixels, decoded, len);
  stbi_image_free(decoded);

  out->width = (uint32_t)width;
  out->height = (uint32_t)height;
  out->data = pixels;
  out->data_len = len;
  return true;
}

/*
 * Copies stored Kitty image pixels into `out` as RGBA8888. Images transmitted
 * as raw RGB, gray, or gray+alpha (e.g. `kitty icat` inside tmux sends f=24)
 * are stored in that format, while the view always consumes RGBA. Returns the
 * byte count written, -needed when `out` is too small, or -1 on bad input.
 */
static jint copy_pixels_as_rgba(GhosttyKittyImageFormat format, const uint8_t *src,
                                size_t src_len, uint32_t width, uint32_t height,
                                uint8_t *out, jlong capacity) {
  size_t bpp;
  switch (format) {
    case GHOSTTY_KITTY_IMAGE_FORMAT_RGBA: bpp = 4; break;
    case GHOSTTY_KITTY_IMAGE_FORMAT_RGB: bpp = 3; break;
    case GHOSTTY_KITTY_IMAGE_FORMAT_GRAY_ALPHA: bpp = 2; break;
    case GHOSTTY_KITTY_IMAGE_FORMAT_GRAY: bpp = 1; break;
    default: return -1;
  }
  if (width == 0 || height == 0 || width > MAX_IMAGE_DIM || height > MAX_IMAGE_DIM) return -1;
  size_t count = (size_t)width * height;
  if (src_len < count * bpp) return -1;
  size_t needed = count * 4;
  if ((jlong)needed > capacity) return -(jint)needed;
  for (size_t i = 0; i < count; i++) {
    const uint8_t *s = src + i * bpp;
    uint8_t *d = out + i * 4;
    switch (bpp) {
      case 4: d[0] = s[0]; d[1] = s[1]; d[2] = s[2]; d[3] = s[3]; break;
      case 3: d[0] = s[0]; d[1] = s[1]; d[2] = s[2]; d[3] = 0xff; break;
      case 2: d[0] = d[1] = d[2] = s[0]; d[3] = s[1]; break;
      default: d[0] = d[1] = d[2] = s[0]; d[3] = 0xff; break;
    }
  }
  return (jint)needed;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
  (void)vm;
  (void)reserved;
  ghostty_sys_set(GHOSTTY_SYS_OPT_DECODE_PNG, (const void *)decode_png);
  return JNI_VERSION_1_6;
}

static void free_handle(TerminalHandle *h) {
  if (!h) return;
  if (h->images) ghostty_render_state_image_iterator_free(h->images);
  if (h->cells) ghostty_render_state_row_cells_free(h->cells);
  if (h->rows) ghostty_render_state_row_iterator_free(h->rows);
  if (h->mouse) ghostty_mouse_encoder_free(h->mouse);
  if (h->encoder) ghostty_key_encoder_free(h->encoder);
  if (h->render) ghostty_render_state_free(h->render);
  if (h->terminal) ghostty_terminal_free(h->terminal);
  free(h);
}

static void on_write_pty(GhosttyTerminal terminal, void *userdata, const uint8_t *data, size_t len) {
  (void)terminal;
  TerminalHandle *h = (TerminalHandle *)userdata;
  if (!h || !data || len == 0) return;
  size_t space = sizeof(h->pending_writes) - h->pending_len;
  if (len > space) {
    /* A truncated reply would send a partial escape sequence to the remote.
     * Drop the whole reply instead. */
    LOGE("pty reply of %zu bytes dropped; %zu bytes free", len, space);
    return;
  }
  memcpy(h->pending_writes + h->pending_len, data, len);
  h->pending_len += len;
}

static bool on_size(GhosttyTerminal terminal, void *userdata, GhosttySizeReportSize *out) {
  (void)terminal;
  TerminalHandle *h = (TerminalHandle *)userdata;
  if (!h || !out) return false;
  out->rows = h->rows_count;
  out->columns = h->cols;
  out->cell_width = h->cell_w;
  out->cell_height = h->cell_h;
  return true;
}

static void set_default_colors(TerminalHandle *h) {
  GhosttyColorRgb fg = {0xD9, 0xE5, 0xF5};
  GhosttyColorRgb bg = {0x04, 0x06, 0x0A};
  GhosttyColorRgb cursor = {0x25, 0xE6, 0xFF};
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_COLOR_FOREGROUND, &fg);
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_COLOR_BACKGROUND, &bg);
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_COLOR_CURSOR, &cursor);

  GhosttyColorRgb palette[256];
  ghostty_color_palette_default(palette);
  const GhosttyColorRgb neon[16] = {
      {0x0B, 0x0F, 0x16}, {0xFF, 0x5C, 0x7A}, {0x7C, 0xFF, 0x9D},
      {0xFF, 0xD1, 0x66}, {0x6B, 0xB8, 0xFF}, {0xFF, 0x6B, 0xE0},
      {0x25, 0xE6, 0xFF}, {0xD9, 0xE5, 0xF5}, {0x1A, 0x23, 0x31},
      {0xFF, 0x8A, 0xA0}, {0xA6, 0xFF, 0xBD}, {0xFF, 0xE0, 0x9C},
      {0x9C, 0xCF, 0xFF}, {0xFF, 0x9B, 0xEA}, {0x7A, 0xF4, 0xFF},
      {0xFF, 0xFF, 0xFF},
  };
  for (int i = 0; i < 16; i++) palette[i] = neon[i];
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_COLOR_PALETTE, palette);
}

JNIEXPORT jlong JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_create(
    JNIEnv *env, jobject thiz, jint cols, jint rows, jint cell_width, jint cell_height) {
  (void)env;
  (void)thiz;
  if (cols < 1 || rows < 1) return 0;
  TerminalHandle *h = calloc(1, sizeof(TerminalHandle));
  if (!h) return 0;
  h->cols = (uint16_t)cols;
  h->rows_count = (uint16_t)rows;
  h->cell_w = (uint32_t)(cell_width > 0 ? cell_width : 1);
  h->cell_h = (uint32_t)(cell_height > 0 ? cell_height : 1);

  GhosttyResult result = ghostty_terminal_new(NULL, &h->terminal, h->cols, h->rows_count);
  if (result != GHOSTTY_SUCCESS || !h->terminal) {
    LOGE("terminal_new failed: %d", result);
    free_handle(h);
    return 0;
  }
  set_default_colors(h);
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_USERDATA, h);
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_WRITE_PTY, (const void *)on_write_pty);
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_SIZE, (const void *)on_size);
  if (ghostty_mouse_encoder_new(NULL, &h->mouse) != GHOSTTY_SUCCESS || !h->mouse) {
    LOGE("mouse encoder allocation failed");
    free_handle(h);
    return 0;
  }
  if (ghostty_key_encoder_new(NULL, &h->encoder) != GHOSTTY_SUCCESS || !h->encoder) {
    LOGE("key encoder allocation failed");
    free_handle(h);
    return 0;
  }

  uint64_t limit = MAX_IMAGE_BYTES;
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_KITTY_IMAGE_STORAGE_LIMIT, &limit);
  bool disabled = false;
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_KITTY_IMAGE_MEDIUM_FILE, &disabled);
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_KITTY_IMAGE_MEDIUM_SHARED_MEM, &disabled);
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_KITTY_IMAGE_MEDIUM_TEMP_FILE, NULL);
  ghostty_terminal_resize(h->terminal, h->cols, h->rows_count, h->cell_w, h->cell_h);

  if (ghostty_render_state_new(NULL, &h->render) != GHOSTTY_SUCCESS ||
      ghostty_render_state_row_iterator_new(NULL, &h->rows) != GHOSTTY_SUCCESS ||
      ghostty_render_state_row_cells_new(NULL, &h->cells) != GHOSTTY_SUCCESS ||
      ghostty_render_state_image_iterator_new(NULL, &h->images) != GHOSTTY_SUCCESS) {
    LOGE("render state allocation failed");
    free_handle(h);
    return 0;
  }
  return (jlong)(intptr_t)h;
}

JNIEXPORT void JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_destroy(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  free_handle((TerminalHandle *)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_feed(
    JNIEnv *env, jobject thiz, jlong handle, jbyteArray bytes) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !bytes) return -1;
  jsize len = (*env)->GetArrayLength(env, bytes);
  if (len <= 0) return 0;
  jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
  if (!data) return -1;
  ghostty_terminal_vt_write(h->terminal, (const uint8_t *)data, (size_t)len);
  (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
  return 0;
}

static GhosttyKey ghostty_key_from_android(jint kc) {
  if (kc >= AKEYCODE_A && kc <= AKEYCODE_Z) return (GhosttyKey)(GHOSTTY_KEY_A + (kc - AKEYCODE_A));
  if (kc >= AKEYCODE_0 && kc <= AKEYCODE_9) return (GhosttyKey)(GHOSTTY_KEY_DIGIT_0 + (kc - AKEYCODE_0));
  if (kc >= AKEYCODE_F1 && kc <= AKEYCODE_F12) return (GhosttyKey)(GHOSTTY_KEY_F1 + (kc - AKEYCODE_F1));
  if (kc >= AKEYCODE_NUMPAD_0 && kc <= AKEYCODE_NUMPAD_9) return (GhosttyKey)(GHOSTTY_KEY_NUMPAD_0 + (kc - AKEYCODE_NUMPAD_0));
  switch (kc) {
    case AKEYCODE_SPACE: return GHOSTTY_KEY_SPACE;
    case AKEYCODE_ENTER: return GHOSTTY_KEY_ENTER;
    case AKEYCODE_NUMPAD_ENTER: return GHOSTTY_KEY_NUMPAD_ENTER;
    case AKEYCODE_DEL: return GHOSTTY_KEY_BACKSPACE;
    case AKEYCODE_TAB: return GHOSTTY_KEY_TAB;
    case AKEYCODE_ESCAPE: return GHOSTTY_KEY_ESCAPE;
    case AKEYCODE_DPAD_UP: return GHOSTTY_KEY_ARROW_UP;
    case AKEYCODE_DPAD_DOWN: return GHOSTTY_KEY_ARROW_DOWN;
    case AKEYCODE_DPAD_LEFT: return GHOSTTY_KEY_ARROW_LEFT;
    case AKEYCODE_DPAD_RIGHT: return GHOSTTY_KEY_ARROW_RIGHT;
    case AKEYCODE_MOVE_HOME: return GHOSTTY_KEY_HOME;
    case AKEYCODE_MOVE_END: return GHOSTTY_KEY_END;
    case AKEYCODE_PAGE_UP: return GHOSTTY_KEY_PAGE_UP;
    case AKEYCODE_PAGE_DOWN: return GHOSTTY_KEY_PAGE_DOWN;
    case AKEYCODE_INSERT: return GHOSTTY_KEY_INSERT;
    case AKEYCODE_FORWARD_DEL: return GHOSTTY_KEY_DELETE;
    case AKEYCODE_GRAVE: return GHOSTTY_KEY_BACKQUOTE;
    case AKEYCODE_MINUS: return GHOSTTY_KEY_MINUS;
    case AKEYCODE_EQUALS: return GHOSTTY_KEY_EQUAL;
    case AKEYCODE_LEFT_BRACKET: return GHOSTTY_KEY_BRACKET_LEFT;
    case AKEYCODE_RIGHT_BRACKET: return GHOSTTY_KEY_BRACKET_RIGHT;
    case AKEYCODE_BACKSLASH: return GHOSTTY_KEY_BACKSLASH;
    case AKEYCODE_SEMICOLON: return GHOSTTY_KEY_SEMICOLON;
    case AKEYCODE_APOSTROPHE: return GHOSTTY_KEY_QUOTE;
    case AKEYCODE_COMMA: return GHOSTTY_KEY_COMMA;
    case AKEYCODE_PERIOD: return GHOSTTY_KEY_PERIOD;
    case AKEYCODE_SLASH: return GHOSTTY_KEY_SLASH;
    case AKEYCODE_NUMPAD_ADD: return GHOSTTY_KEY_NUMPAD_ADD;
    case AKEYCODE_NUMPAD_SUBTRACT: return GHOSTTY_KEY_NUMPAD_SUBTRACT;
    case AKEYCODE_NUMPAD_MULTIPLY: return GHOSTTY_KEY_NUMPAD_MULTIPLY;
    case AKEYCODE_NUMPAD_DIVIDE: return GHOSTTY_KEY_NUMPAD_DIVIDE;
    case AKEYCODE_NUMPAD_DOT: return GHOSTTY_KEY_NUMPAD_DECIMAL;
    case AKEYCODE_NUMPAD_COMMA: return GHOSTTY_KEY_NUMPAD_COMMA;
    case AKEYCODE_SHIFT_LEFT: return GHOSTTY_KEY_SHIFT_LEFT;
    case AKEYCODE_SHIFT_RIGHT: return GHOSTTY_KEY_SHIFT_RIGHT;
    case AKEYCODE_CTRL_LEFT: return GHOSTTY_KEY_CONTROL_LEFT;
    case AKEYCODE_CTRL_RIGHT: return GHOSTTY_KEY_CONTROL_RIGHT;
    case AKEYCODE_ALT_LEFT: return GHOSTTY_KEY_ALT_LEFT;
    case AKEYCODE_ALT_RIGHT: return GHOSTTY_KEY_ALT_RIGHT;
    case AKEYCODE_META_LEFT: return GHOSTTY_KEY_META_LEFT;
    case AKEYCODE_META_RIGHT: return GHOSTTY_KEY_META_RIGHT;
    default: return GHOSTTY_KEY_UNIDENTIFIED;
  }
}

JNIEXPORT jbyteArray JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_encodeKey(
    JNIEnv *env, jobject thiz, jlong handle, jint key_code, jint mods, jint action, jstring text) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->encoder) return NULL;
  GhosttyKeyEvent event = NULL;
  if (ghostty_key_event_new(NULL, &event) != GHOSTTY_SUCCESS || !event) return NULL;
  ghostty_key_encoder_set_from_terminal(h->encoder, h->terminal);
  bool alt_escape = true;
  ghostty_key_encoder_set(h->encoder, GHOSTTY_KEY_ENCODER_OPT_ALT_ESC_PREFIX, &alt_escape);
  ghostty_key_event_set_action(event, (GhosttyKeyAction)action);
  ghostty_key_event_set_key(event, ghostty_key_from_android(key_code));
  ghostty_key_event_set_mods(event, (GhosttyMods)mods);
  const char *text_c = text ? (*env)->GetStringUTFChars(env, text, NULL) : NULL;
  if (text_c) {
    GhosttyString str = {(const uint8_t *)text_c, strlen(text_c)};
    ghostty_key_event_set_utf8(event, str);
  }
  size_t needed = 0;
  GhosttyResult rc = ghostty_key_encoder_encode(h->encoder, event, NULL, 0, &needed);
  jbyteArray out = NULL;
  if ((rc == GHOSTTY_SUCCESS || rc == GHOSTTY_OUT_OF_SPACE) && needed > 0 && needed <= 256) {
    uint8_t buf[256];
    size_t written = 0;
    GhosttyResult encoded = ghostty_key_encoder_encode(h->encoder, event, buf, sizeof(buf), &written);
    if (encoded == GHOSTTY_SUCCESS && written > 0) {
      out = (*env)->NewByteArray(env, (jsize)written);
      if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)written, (const jbyte *)buf);
    }
  }
  if (text_c) (*env)->ReleaseStringUTFChars(env, text, text_c);
  ghostty_key_event_free(event);
  return out;
}

typedef struct {
  const uint8_t *ptr;
  size_t len;
} PasteData;

static bool paste_read(void *userdata, GhosttyString mime, GhosttyWriter writer) {
  if (mime.len < 5 || memcmp(mime.ptr, "text/", 5) != 0) return false;
  PasteData *data = (PasteData *)userdata;
  if (data->len == 0) return true;
  return writer.write(writer.userdata, data->ptr, data->len);
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_paste(
    JNIEnv *env, jobject thiz, jlong handle, jstring text, jboolean allow_unsafe) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal || !text) return -1;
  const char *text_c = (*env)->GetStringUTFChars(env, text, NULL);
  if (!text_c) return -1;
  GhosttyString mime = {(const uint8_t *)"text/plain", 10};
  PasteData data = {(const uint8_t *)text_c, strlen(text_c)};
  GhosttyPaste paste = GHOSTTY_INIT_SIZED(GhosttyPaste);
  paste.location = GHOSTTY_CLIPBOARD_LOCATION_STANDARD;
  paste.source = GHOSTTY_PASTE_SOURCE_CLIPBOARD;
  paste.mimes = &mime;
  paste.mimes_len = 1;
  paste.reader.read = paste_read;
  paste.reader.userdata = &data;
  paste.allow_unsafe = allow_unsafe ? true : false;
  bool pasted = false;
  GhosttyResult result = ghostty_terminal_paste(h->terminal, &paste, &pasted);
  (*env)->ReleaseStringUTFChars(env, text, text_c);
  if (result == GHOSTTY_SUCCESS) return pasted ? 0 : 1;
  if (result == GHOSTTY_REJECTED) return 3;
  LOGE("terminal paste failed: %d", result);
  return -1;
}

JNIEXPORT jbyteArray JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_drainWrites(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || h->pending_len == 0) return NULL;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)h->pending_len);
  if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)h->pending_len, (const jbyte *)h->pending_writes);
  h->pending_len = 0;
  return out;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_resize(
    JNIEnv *env, jobject thiz, jlong handle, jint cols, jint rows,
    jint cell_width, jint cell_height) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || cols < 1 || rows < 1) return -1;
  h->cols = (uint16_t)cols;
  h->rows_count = (uint16_t)rows;
  h->cell_w = (uint32_t)(cell_width > 0 ? cell_width : 1);
  h->cell_h = (uint32_t)(cell_height > 0 ? cell_height : 1);
  return ghostty_terminal_resize(h->terminal, h->cols, h->rows_count, h->cell_w, h->cell_h) ==
                 GHOSTTY_SUCCESS
             ? 0
             : -1;
}

static bool append_text(uint8_t *pool, uint32_t *pool_len, const uint8_t *bytes,
                        uint32_t len, uint32_t *out_off) {
  if (*pool_len + len > TEXT_POOL_BYTES) return false;
  *out_off = *pool_len;
  memcpy(pool + *pool_len, bytes, len);
  *pool_len += len;
  return true;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_render(
    JNIEnv *env, jobject thiz, jlong handle, jobject out_buffer) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !out_buffer) return -1;
  uint8_t *out = (uint8_t *)(*env)->GetDirectBufferAddress(env, out_buffer);
  jlong capacity = (*env)->GetDirectBufferCapacity(env, out_buffer);
  if (!out || capacity < HEADER_INTS * 4) return -2;

  if (ghostty_render_state_update(h->render, h->terminal) != GHOSTTY_SUCCESS) return -1;

  uint16_t cols = 0, rows = 0;
  if (ghostty_render_state_get(h->render, GHOSTTY_RENDER_STATE_DATA_COLS, &cols) != GHOSTTY_SUCCESS ||
      ghostty_render_state_get(h->render, GHOSTTY_RENDER_STATE_DATA_ROWS, &rows) != GHOSTTY_SUCCESS) {
    return -1;
  }
  if (cols != h->cols || rows != h->rows_count) {
    h->cols = cols;
    h->rows_count = rows;
    ghostty_terminal_resize(h->terminal, cols, rows, h->cell_w, h->cell_h);
    ghostty_render_state_update(h->render, h->terminal);
  }

  GhosttyRenderStateColors colors;
  memset(&colors, 0, sizeof(colors));
  colors.size = sizeof(colors);
  ghostty_render_state_get(h->render, GHOSTTY_RENDER_STATE_DATA_COLORS, &colors);

  GhosttyRenderStateCursor cursor;
  memset(&cursor, 0, sizeof(cursor));
  cursor.size = sizeof(cursor);
  ghostty_render_state_get(h->render, GHOSTTY_RENDER_STATE_DATA_CURSOR, &cursor);

  uint32_t cell_count = (uint32_t)cols * (uint32_t)rows;
  if (cell_count == 0) return -1;
  FrameCell *frame_cells = calloc(cell_count, sizeof(FrameCell));
  uint8_t *text_pool = calloc(1, TEXT_POOL_BYTES);
  if (!frame_cells || !text_pool) {
    free(frame_cells);
    free(text_pool);
    return -3;
  }
  uint32_t text_len = 0;
  uint32_t palette_seed = 0;

  GhosttyRenderStateRowIterator row_iter = h->rows;
  ghostty_render_state_get(h->render, GHOSTTY_RENDER_STATE_DATA_ROW_ITERATOR, &row_iter);
  uint32_t row_index = 0;
  while (ghostty_render_state_row_iterator_next(row_iter) && row_index < rows) {
    GhosttyRenderStateRowCells cell_iter = h->cells;
    if (ghostty_render_state_row_get(row_iter, GHOSTTY_RENDER_STATE_ROW_DATA_CELLS,
                                     &cell_iter) != GHOSTTY_SUCCESS) {
      row_index++;
      continue;
    }
    uint32_t col = 0;
    while (col < cols && ghostty_render_state_row_cells_next(cell_iter)) {
      FrameCell *cell = &frame_cells[row_index * cols + col];
      GhosttyStyle style;
      memset(&style, 0, sizeof(style));
      if (ghostty_render_state_row_cells_get(cell_iter, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_STYLE,
                                             &style) == GHOSTTY_SUCCESS) {
        uint32_t flags = 0;
        if (style.flags & GHOSTTY_STYLE_FLAG_BOLD) flags |= 1u;
        if (style.flags & GHOSTTY_STYLE_FLAG_ITALIC) flags |= 2u;
        if (style.flags & GHOSTTY_STYLE_FLAG_FAINT) flags |= 4u;
        if (GHOSTTY_STYLE_UNDERLINE(style) != GHOSTTY_SGR_UNDERLINE_NONE) flags |= 8u;
        if (style.flags & GHOSTTY_STYLE_FLAG_STRIKETHROUGH) flags |= 16u;
        if (style.flags & GHOSTTY_STYLE_FLAG_INVERSE) flags |= 32u;
        if (style.flags & GHOSTTY_STYLE_FLAG_INVISIBLE) flags |= 64u;
        if (style.flags & GHOSTTY_STYLE_FLAG_OVERLINE) flags |= 128u;
        cell->style = flags;
      }
      bool selected = false;
      if (ghostty_render_state_row_cells_get(cell_iter, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_SELECTED,
                                             &selected) == GHOSTTY_SUCCESS && selected) {
        cell->style |= 256u;
      }

      GhosttyColorRgb fg = colors.foreground;
      GhosttyColorRgb bg = colors.background;
      GhosttyColorRgb tmp;
      if (ghostty_render_state_row_cells_get(cell_iter, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_FG_COLOR,
                                             &tmp) == GHOSTTY_SUCCESS) {
        fg = tmp;
      } else if (style.fg_color.tag != GHOSTTY_STYLE_COLOR_NONE) {
        fg = colors.foreground;
      }
      if (ghostty_render_state_row_cells_get(cell_iter, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_BG_COLOR,
                                             &tmp) == GHOSTTY_SUCCESS) {
        bg = tmp;
      }
      cell->fg = rgb_argb(fg);
      cell->bg = rgb_argb(bg);

      uint8_t text_bytes[256];
      GhosttyBuffer grapheme = {.ptr = text_bytes, .cap = sizeof(text_bytes)};
      if (ghostty_render_state_row_cells_get(cell_iter,
                                             GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_GRAPHEMES_UTF8,
                                             &grapheme) == GHOSTTY_SUCCESS &&
          grapheme.len > 0) {
        uint32_t off = 0;
        if (append_text(text_pool, &text_len, text_bytes, (uint32_t)grapheme.len, &off)) {
          cell->text_off = off;
          cell->text_len = (uint32_t)grapheme.len;
        }
      }

      GhosttyCell raw = 0;
      if (ghostty_render_state_row_cells_get(cell_iter, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_RAW,
                                             &raw) == GHOSTTY_SUCCESS) {
        GhosttyCellWide wide = GHOSTTY_CELL_WIDE_NARROW;
        ghostty_cell_get(raw, GHOSTTY_CELL_DATA_WIDE, &wide);
        cell->width = (wide == GHOSTTY_CELL_WIDE_WIDE) ? 2u : (wide == GHOSTTY_CELL_WIDE_NARROW ? 1u : 0u);
      } else {
        cell->width = 1;
      }
      col++;
      palette_seed++;
    }
    while (col < cols) {
      frame_cells[row_index * cols + col].width = 1;
      frame_cells[row_index * cols + col].fg = rgb_argb(colors.foreground);
      frame_cells[row_index * cols + col].bg = rgb_argb(colors.background);
      col++;
    }
    row_index++;
  }
  while (row_index < rows) {
    for (uint32_t col = 0; col < cols; col++) {
      FrameCell *cell = &frame_cells[row_index * cols + col];
      cell->width = 1;
      cell->fg = rgb_argb(colors.foreground);
      cell->bg = rgb_argb(colors.background);
    }
    row_index++;
  }
  (void)palette_seed;

  FrameImage frame_images[MAX_IMAGES];
  uint32_t image_count = 0;
  GhosttyRenderStateImageIterator image_iter = h->images;
  if (ghostty_render_state_get(h->render, GHOSTTY_RENDER_STATE_DATA_IMAGE_ITERATOR,
                               &image_iter) == GHOSTTY_SUCCESS) {
    while (image_count < MAX_IMAGES && ghostty_render_state_image_iterator_next(image_iter)) {
      GhosttyImageProtocol protocol;
      if (ghostty_render_state_image_get(image_iter,
                                         GHOSTTY_RENDER_STATE_IMAGE_DATA_PROTOCOL,
                                         &protocol) != GHOSTTY_SUCCESS ||
          protocol != GHOSTTY_IMAGE_PROTOCOL_KITTY) {
        continue;
      }
      FrameImage *img = &frame_images[image_count];
      uint32_t image_id = 0, placement_id = 0, cols_img = 0, rows_img = 0;
      uint32_t offset_x = 0, offset_y = 0, width = 0, height = 0;
      uint32_t sx = 0, sy = 0, sw = 0, sh = 0;
      uint64_t generation = 0;
      GhosttyImageLayer layer = GHOSTTY_IMAGE_LAYER_BELOW_TEXT;
      int32_t z = 0, col = 0, row = 0;
      GhosttyRenderStateImageData keys[] = {
          GHOSTTY_RENDER_STATE_IMAGE_DATA_IMAGE_ID,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_IMAGE_GENERATION,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_LAYER,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_Z,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_VIEWPORT_COL,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_VIEWPORT_ROW,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_CELL_OFFSET_X,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_CELL_OFFSET_Y,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_PIXEL_WIDTH,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_PIXEL_HEIGHT,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_SOURCE_X,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_SOURCE_Y,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_SOURCE_WIDTH,
          GHOSTTY_RENDER_STATE_IMAGE_DATA_SOURCE_HEIGHT,
      };
      void *values[] = {
          &image_id, &generation, &layer, &z, &col, &row, &offset_x, &offset_y,
          &width, &height, &sx, &sy, &sw, &sh,
      };
      if (ghostty_render_state_image_get_multi(image_iter, 14, keys, values, NULL) !=
          GHOSTTY_SUCCESS) {
        continue;
      }
      img->image_id = image_id;
      img->generation_lo = (uint32_t)(generation & 0xffffffffu);
      img->generation_hi = (uint32_t)(generation >> 32);
      img->layer = (int32_t)layer;
      img->z = z;
      img->col = col;
      img->row = row;
      img->offset_x = offset_x;
      img->offset_y = offset_y;
      img->width = width;
      img->height = height;
      img->source_x = sx;
      img->source_y = sy;
      img->source_width = sw;
      img->source_height = sh;
      (void)placement_id;
      (void)cols_img;
      (void)rows_img;
      image_count++;
    }
  }

  size_t total = (size_t)HEADER_INTS * 4 + (size_t)cell_count * CELL_INTS * 4 +
                 (size_t)image_count * IMAGE_INTS * 4 + text_len;
  if ((jlong)total > capacity) {
    free(frame_cells);
    free(text_pool);
    return -(jint)total;
  }

  int32_t header[HEADER_INTS] = {0};
  header[0] = (int32_t)FRAME_MAGIC;
  header[1] = FRAME_VERSION;
  header[2] = cols;
  header[3] = rows;
  header[4] = cursor.viewport_has_value ? cursor.viewport_y : 0;
  header[5] = cursor.viewport_has_value ? cursor.viewport_x : 0;
  header[6] = (cursor.visible ? 1 : 0) | (cursor.blinking ? 2 : 0);
  header[7] = cursor.visual_style == GHOSTTY_CURSOR_STYLE_BAR ? 1
               : cursor.visual_style == GHOSTTY_CURSOR_STYLE_UNDERLINE ? 2
                                                                       : 0;
  header[8] = (int32_t)image_count;
  header[9] = (int32_t)cell_count;
  header[10] = (int32_t)text_len;
  header[11] = 0;
  memcpy(out, header, sizeof(header));
  size_t offset = sizeof(header);
  memcpy(out + offset, frame_cells, (size_t)cell_count * CELL_INTS * 4);
  offset += (size_t)cell_count * CELL_INTS * 4;
  memcpy(out + offset, frame_images, (size_t)image_count * IMAGE_INTS * 4);
  offset += (size_t)image_count * IMAGE_INTS * 4;
  memcpy(out + offset, text_pool, text_len);
  offset += text_len;

  free(frame_cells);
  free(text_pool);
  return (jint)offset;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_imageInfo(
    JNIEnv *env, jobject thiz, jlong handle, jint image_id, jintArray out_info) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !out_info) return -1;
  GhosttyKittyGraphics graphics = NULL;
  if (ghostty_terminal_get(h->terminal, GHOSTTY_TERMINAL_DATA_KITTY_GRAPHICS, &graphics) !=
          GHOSTTY_SUCCESS ||
      !graphics) {
    return -1;
  }
  GhosttyKittyGraphicsImage image = ghostty_kitty_graphics_image(graphics, (uint32_t)image_id);
  if (!image) return -1;
  uint32_t width = 0, height = 0;
  uint64_t generation = 0;
  GhosttyKittyGraphicsImageData keys[] = {
      GHOSTTY_KITTY_GRAPHICS_IMAGE_DATA_WIDTH,
      GHOSTTY_KITTY_GRAPHICS_IMAGE_DATA_HEIGHT,
      GHOSTTY_KITTY_GRAPHICS_IMAGE_DATA_GENERATION,
  };
  void *values[] = {&width, &height, &generation};
  if (ghostty_kitty_graphics_image_get_multi(image, 3, keys, values, NULL) != GHOSTTY_SUCCESS) {
    return -1;
  }
  jint info[2] = {(jint)width, (jint)height};
  (*env)->SetIntArrayRegion(env, out_info, 0, 2, info);
  return 0;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_imagePixels(
    JNIEnv *env, jobject thiz, jlong handle, jint image_id, jobject out_buffer) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !out_buffer) return -1;
  uint8_t *out = (uint8_t *)(*env)->GetDirectBufferAddress(env, out_buffer);
  jlong capacity = (*env)->GetDirectBufferCapacity(env, out_buffer);
  if (!out || capacity <= 0) return -1;
  GhosttyKittyGraphics graphics = NULL;
  if (ghostty_terminal_get(h->terminal, GHOSTTY_TERMINAL_DATA_KITTY_GRAPHICS, &graphics) !=
          GHOSTTY_SUCCESS ||
      !graphics) {
    return -1;
  }
  GhosttyKittyGraphicsImage image = ghostty_kitty_graphics_image(graphics, (uint32_t)image_id);
  if (!image) return -1;
  uint32_t width = 0, height = 0;
  GhosttyKittyImageFormat format = GHOSTTY_KITTY_IMAGE_FORMAT_RGBA;
  GhosttyString pixels = {0};
  GhosttyKittyGraphicsImageData keys[] = {
      GHOSTTY_KITTY_GRAPHICS_IMAGE_DATA_WIDTH,
      GHOSTTY_KITTY_GRAPHICS_IMAGE_DATA_HEIGHT,
      GHOSTTY_KITTY_GRAPHICS_IMAGE_DATA_FORMAT,
      GHOSTTY_KITTY_GRAPHICS_IMAGE_DATA_PIXELS,
  };
  void *values[] = {&width, &height, &format, &pixels};
  if (ghostty_kitty_graphics_image_get_multi(image, 4, keys, values, NULL) != GHOSTTY_SUCCESS ||
      !pixels.ptr || pixels.len == 0) {
    return -1;
  }
  return copy_pixels_as_rgba(format, pixels.ptr, pixels.len, width, height, out, capacity);
}

JNIEXPORT jboolean JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_modeEnabled(
    JNIEnv *env, jobject thiz, jlong handle, jint mode, jboolean ansi) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return JNI_FALSE;
  GhosttyTerminalModeConfig config;
  config.mode = ghostty_mode_new((uint16_t)mode, ansi ? true : false);
  config.value = false;
  if (ghostty_terminal_get(h->terminal, GHOSTTY_TERMINAL_DATA_MODE, &config) != GHOSTTY_SUCCESS) {
    return JNI_FALSE;
  }
  return config.value ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_encodeFocus(
    JNIEnv *env, jobject thiz, jlong handle, jboolean focused) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return NULL;
  uint8_t buf[16];
  size_t written = 0;
  GhosttyResult result = ghostty_focus_encode(
      focused ? GHOSTTY_FOCUS_GAINED : GHOSTTY_FOCUS_LOST, buf, sizeof(buf), &written);
  if (result != GHOSTTY_SUCCESS || written == 0) return NULL;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)written);
  if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)written, (const jbyte *)buf);
  return out;
}

JNIEXPORT jbyteArray JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_encodeMouse(
    JNIEnv *env, jobject thiz, jlong handle, jint action, jint button, jint mods,
    jfloat x, jfloat y, jint screen_w, jint screen_h, jint cell_w, jint cell_h) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->mouse) return NULL;
  ghostty_mouse_encoder_set_from_terminal(h->mouse, h->terminal);
  GhosttyMouseEncoderSize size = GHOSTTY_INIT_SIZED(GhosttyMouseEncoderSize);
  size.screen_width = (uint32_t)(screen_w > 0 ? screen_w : 1);
  size.screen_height = (uint32_t)(screen_h > 0 ? screen_h : 1);
  size.cell_width = (uint32_t)(cell_w > 0 ? cell_w : 1);
  size.cell_height = (uint32_t)(cell_h > 0 ? cell_h : 1);
  ghostty_mouse_encoder_set(h->mouse, GHOSTTY_MOUSE_ENCODER_OPT_SIZE, &size);
  GhosttyMouseEvent event = NULL;
  if (ghostty_mouse_event_new(NULL, &event) != GHOSTTY_SUCCESS || !event) return NULL;
  ghostty_mouse_event_set_action(event, (GhosttyMouseAction)action);
  if (button > 0) ghostty_mouse_event_set_button(event, (GhosttyMouseButton)button);
  else ghostty_mouse_event_clear_button(event);
  ghostty_mouse_event_set_mods(event, (GhosttyMods)mods);
  ghostty_mouse_event_set_position(event, (GhosttyMousePosition){x, y});
  uint8_t buf[128];
  size_t written = 0;
  GhosttyResult result = ghostty_mouse_encoder_encode(h->mouse, event, buf, sizeof(buf), &written);
  ghostty_mouse_event_free(event);
  if (result != GHOSTTY_SUCCESS || written == 0) return NULL;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)written);
  if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)written, (const jbyte *)buf);
  return out;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_scrollViewport(
    JNIEnv *env, jobject thiz, jlong handle, jint delta) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return -1;
  GhosttyTerminalScrollViewport behavior;
  behavior.tag = GHOSTTY_TERMINAL_SCROLL_VIEWPORT_DELTA;
  behavior.value.delta = (intptr_t)delta;
  return ghostty_terminal_scroll_viewport(h->terminal, behavior) == GHOSTTY_SUCCESS ? 0 : -1;
}

JNIEXPORT jlongArray JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_scrollbar(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return NULL;
  GhosttyTerminalScrollbar bar;
  if (ghostty_terminal_get(h->terminal, GHOSTTY_TERMINAL_DATA_SCROLLBAR, &bar) != GHOSTTY_SUCCESS) {
    return NULL;
  }
  jlong values[3] = {(jlong)bar.total, (jlong)bar.offset, (jlong)bar.len};
  jlongArray out = (*env)->NewLongArray(env, 3);
  if (out) (*env)->SetLongArrayRegion(env, out, 0, 3, values);
  return out;
}

static bool grid_ref_at(TerminalHandle *h, int row, int col, GhosttyGridRef *out) {
  GhosttyPoint point;
  point.tag = GHOSTTY_POINT_TAG_ACTIVE;
  point.value.coordinate.x = (uint16_t)col;
  point.value.coordinate.y = (uint32_t)row;
  return ghostty_terminal_grid_ref(h->terminal, point, out) == GHOSTTY_SUCCESS;
}

static bool viewport_grid_ref_at(TerminalHandle *h, int row, int col, GhosttyGridRef *out) {
  if (!h || !h->terminal) return false;
  if (row < 0 || row >= (int)h->rows_count) return false;
  if (col < 0 || col >= (int)h->cols) return false;
  GhosttyPoint point;
  point.tag = GHOSTTY_POINT_TAG_VIEWPORT;
  point.value.coordinate.x = (uint16_t)col;
  point.value.coordinate.y = (uint32_t)row;
  return ghostty_terminal_grid_ref(h->terminal, point, out) == GHOSTTY_SUCCESS;
}

JNIEXPORT jstring JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_hyperlinkAt(
    JNIEnv *env, jobject thiz, jlong handle, jint row, jint col) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  GhosttyGridRef ref;
  if (!viewport_grid_ref_at(h, row, col, &ref)) return NULL;
  size_t len = 0;
  if (ghostty_grid_ref_hyperlink_uri(&ref, NULL, 0, &len) != GHOSTTY_OUT_OF_SPACE ||
      len == 0 || len > 16384) {
    return NULL;
  }
  uint8_t *buf = calloc(len + 1, 1);
  if (!buf) return NULL;
  size_t written = 0;
  GhosttyResult result = ghostty_grid_ref_hyperlink_uri(&ref, buf, len, &written);
  jstring out = NULL;
  if (result == GHOSTTY_SUCCESS && written > 0) {
    out = (*env)->NewStringUTF(env, (const char *)buf);
  }
  free(buf);
  return out;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_rowFlags(
    JNIEnv *env, jobject thiz, jlong handle, jint row) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  GhosttyGridRef ref;
  if (!viewport_grid_ref_at(h, row, 0, &ref)) return 0;
  GhosttyRow grid_row;
  if (ghostty_grid_ref_row(&ref, &grid_row) != GHOSTTY_SUCCESS) return 0;
  bool wrapped = false;
  bool continuation = false;
  ghostty_row_get(grid_row, GHOSTTY_ROW_DATA_WRAP, &wrapped);
  ghostty_row_get(grid_row, GHOSTTY_ROW_DATA_WRAP_CONTINUATION, &continuation);
  return (wrapped ? 1 : 0) | (continuation ? 2 : 0);
}

static bool cell_is_word(TerminalHandle *h, int row, int col) {
  if (col < 0 || col >= (int)h->cols) return false;
  GhosttyGridRef ref;
  if (!grid_ref_at(h, row, col, &ref)) return false;
  uint32_t buf[8];
  size_t written = 0;
  if (ghostty_grid_ref_graphemes(&ref, buf, 8, &written) != GHOSTTY_SUCCESS || written == 0) {
    return false;
  }
  uint32_t cp = buf[0];
  return (cp >= 'a' && cp <= 'z') || (cp >= 'A' && cp <= 'Z') ||
         (cp >= '0' && cp <= '9') || cp == '_' || cp == '-';
}

JNIEXPORT jboolean JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_selectWord(
    JNIEnv *env, jobject thiz, jlong handle, jint row, jint col) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return JNI_FALSE;
  GhosttyGridRef ref;
  if (!grid_ref_at(h, row, col, &ref)) return JNI_FALSE;
  GhosttyTerminalSelectWordOptions options = GHOSTTY_INIT_SIZED(GhosttyTerminalSelectWordOptions);
  options.ref = ref;
  GhosttySelection selection;
  if (ghostty_terminal_select_word(h->terminal, &options, &selection) != GHOSTTY_SUCCESS) {
    return JNI_FALSE;
  }
  if (ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_SELECTION, &selection) != GHOSTTY_SUCCESS) {
    return JNI_FALSE;
  }
  int anchor_col = col;
  while (anchor_col > 0 && cell_is_word(h, row, anchor_col - 1)) anchor_col--;
  h->sel_anchor_row = row;
  h->sel_anchor_col = anchor_col;
  return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_extendSelection(
    JNIEnv *env, jobject thiz, jlong handle, jint row, jint col) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return JNI_FALSE;
  int end_col = col;
  while (end_col + 1 < (int)h->cols && cell_is_word(h, row, end_col + 1)) end_col++;
  GhosttyGridRef start;
  GhosttyGridRef end;
  if (!grid_ref_at(h, h->sel_anchor_row, h->sel_anchor_col, &start)) return JNI_FALSE;
  if (!grid_ref_at(h, row, end_col, &end)) return JNI_FALSE;
  GhosttySelection selection;
  memset(&selection, 0, sizeof(selection));
  selection.start = start;
  selection.end = end;
  selection.rectangle = false;
  return ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_SELECTION, &selection) == GHOSTTY_SUCCESS
             ? JNI_TRUE
             : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_clearSelection(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return;
  ghostty_terminal_set(h->terminal, GHOSTTY_TERMINAL_OPT_SELECTION, NULL);
}

JNIEXPORT jstring JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_selectionText(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return NULL;
  GhosttySelection selection;
  if (ghostty_terminal_get(h->terminal, GHOSTTY_TERMINAL_DATA_SELECTION, &selection) != GHOSTTY_SUCCESS) {
    return NULL;
  }
  GhosttyFormatter formatter = NULL;
  if (ghostty_formatter_terminal_new(NULL, &formatter, h->terminal) != GHOSTTY_SUCCESS || !formatter) {
    return NULL;
  }
  jstring out = NULL;
  if (ghostty_formatter_set(formatter, GHOSTTY_FORMATTER_OPT_SELECTION, &selection) == GHOSTTY_SUCCESS) {
    uint8_t *text = NULL;
    size_t len = 0;
    if (ghostty_formatter_format_alloc(formatter, NULL, &text, &len) == GHOSTTY_SUCCESS && text) {
      char *terminated = malloc(len + 1);
      if (terminated) {
        memcpy(terminated, text, len);
        terminated[len] = '\0';
        out = (*env)->NewStringUTF(env, terminated);
        free(terminated);
      }
      ghostty_free(NULL, text, len);
    }
  }
  ghostty_formatter_free(formatter);
  return out;
}

JNIEXPORT jlong JNICALL
Java_com_dlawregiets_baassh_core_terminal_NativeTerminal_animationTick(
    JNIEnv *env, jobject thiz, jlong handle, jlong now_ms) {
  (void)env;
  (void)thiz;
  TerminalHandle *h = (TerminalHandle *)(intptr_t)handle;
  if (!h || !h->terminal) return -1;
  GhosttyKittyGraphics graphics = NULL;
  if (ghostty_terminal_get(h->terminal, GHOSTTY_TERMINAL_DATA_KITTY_GRAPHICS, &graphics) != GHOSTTY_SUCCESS ||
      !graphics) {
    return -1;
  }
  uint64_t next = 0;
  if (ghostty_kitty_graphics_animation_tick(graphics, (uint64_t)now_ms, &next) != GHOSTTY_SUCCESS) {
    return -1;
  }
  return (jlong)next;
}
