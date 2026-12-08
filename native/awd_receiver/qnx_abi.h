/* Minimal QNX 6.5 armle-v7 soft-float ABI, matched to the supplied J5 libc.
 * No QNX SDK headers or Linux syscall numbers are used by the target build.
 */
#ifndef AWD_QNX_ABI_H
#define AWD_QNX_ABI_H
#ifdef AWD_HOST
#define _POSIX_C_SOURCE 200809L
#include <sys/types.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <unistd.h>
#include <time.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#else
typedef unsigned int size_t;
typedef int ssize_t;
typedef unsigned int uintptr_t;
typedef struct ar_FILE FILE;
struct timespec { long tv_sec; long tv_nsec; };
#define NULL ((void *)0)
#define CLOCK_MONOTONIC 2
#define O_RDONLY 0
#define O_WRONLY 1
#define O_CREAT 0x0100
#define O_TRUNC 0x0200
#define O_EXCL 0x0400
#define SIGINT 2
#define SIGTERM 15
#define SIGHUP 1
#define SIGALRM 14
#define SIG_DFL ((void (*)(int))0)
#define SIG_IGN ((void (*)(int))1)
int open(const char *, int, ...);
int close(int);
ssize_t read(int, void *, size_t);
ssize_t write(int, const void *, size_t);
int unlink(const char *);
int getpid(void);
int clock_gettime(int, struct timespec *);
int nanosleep(const struct timespec *, struct timespec *);
typedef void (*ar_signal_handler)(int);
ar_signal_handler signal(int, ar_signal_handler);
unsigned alarm(unsigned);
int snprintf(char *, size_t, const char *, ...);
int vsnprintf(char *, size_t, const char *, __builtin_va_list);
int strcmp(const char *, const char *);
size_t strlen(const char *);
void *memcpy(void *, const void *, size_t);
void *memset(void *, int, size_t);
unsigned long strtoul(const char *, char **, int);
void exit(int);
int ThreadCtl(int, void *);
uintptr_t mmap_device_io(size_t, unsigned long long);
int munmap_device_io(uintptr_t, size_t);
#endif
#endif
