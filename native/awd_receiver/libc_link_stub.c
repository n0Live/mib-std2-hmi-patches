/* Link-time names only. NEVER distribute/install this stub library on QNX.
 * Every symbol is verified against the supplied real J5 libc after linking.
 */
#define STUB(name) void name(void) {}
STUB(_init_libc) STUB(exit) STUB(strlen) STUB(write) STUB(strcmp) STUB(strtoul)
STUB(getpid) STUB(snprintf) STUB(vsnprintf) STUB(open) STUB(close)
STUB(clock_gettime) STUB(nanosleep) STUB(unlink) STUB(read) STUB(ThreadCtl)
STUB(mmap_device_io) STUB(signal) STUB(alarm) STUB(memset) STUB(memcpy) STUB(__aeabi_uldivmod)
