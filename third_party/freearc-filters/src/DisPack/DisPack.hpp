#ifndef __DIS_HPP__
#define __DIS_HPP__

#include <stdint.h>
#include <stddef.h>
typedef uint8_t  uint8;
typedef int8_t   int8;
typedef uint16_t uint16;
typedef int16_t  int16;
typedef uint32_t uint32;
typedef int32_t  int32;
typedef uint64_t uint64;
typedef int64_t  int64;

#pragma warning (disable : 4244)    // 'double' to 'float'
//#pragma warning (disable : 4018)  // signed/unsigned mismatch

typedef uint8             sU8;
typedef int8              sS8;
typedef uint16            sU16;
typedef int16             sS16;
typedef uint32            sU32;
typedef int32             sS32;
typedef uint64            sU64;
typedef int64             sS64;
typedef int               sInt;
typedef char              sChar;
typedef bool              sBool;
typedef float             sF32;
typedef double            sF64;

#define sTRUE             true
#define sFALSE            false
#define TRUE              1
#define FALSE             0

static inline uint16_t value16(const void *p) {
  const uint8_t *b = (const uint8_t *)p;
  return (uint16_t)b[0] | ((uint16_t)b[1] << 8);
}
static inline uint32_t value32(const void *p) {
  const uint8_t *b = (const uint8_t *)p;
  return (uint32_t)b[0] | ((uint32_t)b[1] << 8) | ((uint32_t)b[2] << 16) | ((uint32_t)b[3] << 24);
}
static inline uint16_t value16b(const void *p) {
  const uint8_t *b = (const uint8_t *)p;
  return ((uint16_t)b[0] << 8) | (uint16_t)b[1];
}
static inline uint32_t value32b(const void *p) {
  const uint8_t *b = (const uint8_t *)p;
  return ((uint32_t)b[0] << 24) | ((uint32_t)b[1] << 16) | ((uint32_t)b[2] << 8) | (uint32_t)b[3];
}
static inline void setvalue16(void *p, uint16_t v) {
  uint8_t *b = (uint8_t *)p; b[0] = (uint8_t)v; b[1] = (uint8_t)(v >> 8);
}
static inline void setvalue16b(void *p, uint16_t v) {
  uint8_t *b = (uint8_t *)p; b[0] = (uint8_t)(v >> 8); b[1] = (uint8_t)v;
}
static inline void setvalue32(void *p, uint32_t v) {
  uint8_t *b = (uint8_t *)p; b[0] = (uint8_t)v; b[1] = (uint8_t)(v >> 8); b[2] = (uint8_t)(v >> 16); b[3] = (uint8_t)(v >> 24);
}
static inline void setvalue32b(void *p, uint32_t v) {
  uint8_t *b = (uint8_t *)p; b[0] = (uint8_t)(v >> 24); b[1] = (uint8_t)(v >> 16); b[2] = (uint8_t)(v >> 8); b[3] = (uint8_t)v;
}


/****************************************************************************/

// Takes "code" as input ("size" bytes), assuming that the first byte will
// be loaded to address "origin" (preferred load address). Returns the
// transformed instruction stream as return value and its size as
// outputSize.
sU8 *DisFilter(sU8 *code,sInt size,sU32 origin,sU32 &outputSize);

// Undo the transform.
sBool DisUnFilter(sU8 *source,sU32 sourceSize,sU8 *dest,sU32 destSize,sU32 memory);

/****************************************************************************/

#endif
