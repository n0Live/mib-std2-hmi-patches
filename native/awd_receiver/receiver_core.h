#ifndef AWD_RECEIVER_CORE_H
#define AWD_RECEIVER_CORE_H
typedef unsigned char ar_u8;
typedef unsigned int ar_u32;
typedef unsigned long long ar_u64;
enum { AR_ALLRAD, AR_WHEELS, AR_ESP, AR_PARAMETERS, AR_INERTIAL, AR_SLOPE, AR_COUNT };
enum { AR_WHEEL_TTL_MS = 250, AR_PARAMETERS_TTL_MS = 3000, AR_SLOPE_TTL_MS = 3000 };
struct ar_ram { ar_u32 tick; ar_u8 dlc, pending[8], promoted[8]; };
struct ar_channel {
    ar_u8 data[8], baseline[8];
    ar_u32 source_tick, baseline_tick, observations, gap_mod16, repeated;
    ar_u64 observed_ns;
    int primed, seen;
    unsigned if2_dlc;
};
enum { AR_SPEED_HISTORY=16, AR_FORCE_PENDING=12, AR_GRADE_WINDOW=64 };
struct ar_grade_speed { ar_u32 tick; int milli_kmh; };
struct ar_grade_force { ar_u64 observed_ns; ar_u32 tick; int force, direction; };
struct ar_grade_point { ar_u32 tick; int force, velocity; };
struct ar_grade {
    struct ar_grade_speed speeds[AR_SPEED_HISTORY];
    struct ar_grade_force pending[AR_FORCE_PENDING];
    struct ar_grade_point window[AR_GRADE_WINDOW];
    unsigned speed_head, speed_count, pending_head, pending_count, head, count;
    ar_u32 zero_since, matched, estimates;
    int zero_active, stopped, direction, integral, sine_ppm, valid;
    ar_u64 observed_ns;
};
struct ar_state {
    struct ar_channel channel[AR_COUNT];
    struct ar_grade grade;
    ar_u64 polls;
    ar_u64 torn_if2, rejected_if2, torn_ram, crc_failed;
    ar_u32 m30_resets;
    ar_u32 m30_tick;
    int m30_primed, if2_target_active;
    unsigned wheel_speed_valid, wheel_speed_milli[4];
};
void ar_init(struct ar_state *);
ar_u8 ar_crc8(const ar_u8 *, unsigned);
int ar_crc_valid(unsigned channel, const ar_u8 *);
int ar_if2(struct ar_state *, const ar_u32 a[5], const ar_u32 b[5], ar_u64 now_ns);
int ar_ram_update(struct ar_state *, unsigned channel, const struct ar_ram *, const struct ar_ram *, ar_u64 now_ns);
int ar_m30_clock(struct ar_state *, ar_u32 tick);
int ar_fresh(const struct ar_channel *, ar_u64 now_ns, unsigned ttl_ms);
void ar_grade_observe(struct ar_state *, unsigned channel, ar_u64 now_ns);
void ar_grade_reset(struct ar_grade *);
int ar_json(const struct ar_state *, char *, unsigned capacity, ar_u64 now_ns,
            ar_u64 started_ns, ar_u32 sequence, int pid, int running, int debug);
#endif
