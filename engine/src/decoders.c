/* Hydrogenoid audio engine — implementations of the single-file decoders.
 * Compiled as C, once. GPL-2.0-or-later for this file; the included
 * libraries are public domain / MIT-0 / MIT. */
#define DR_WAV_IMPLEMENTATION
#define DR_WAV_NO_STDIO
#include "../third_party/dr_wav.h"

#define DR_FLAC_IMPLEMENTATION
#define DR_FLAC_NO_STDIO
#include "../third_party/dr_flac.h"

#define STB_VORBIS_NO_STDIO
#define STB_VORBIS_NO_PUSHDATA_API
#include "../third_party/stb_vorbis.c"
