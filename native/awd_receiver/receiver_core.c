/* Decode only the verified build's channels. No hardware writes or I/O here.
 * ALR scale: OpenHaldex-C6 0588d4f4 hdxDecodeGen50 (nominal command, not sensor).
 * ESP fields: M30 native handlers and opendbc c4567c88 vw_mqb.dbc.
 * CRC DataIDs: OpenHaldex-C6 0588d4f4 OpenHaldexC6_globals.cpp.
 */
#include "qnx_abi.h"
#include "receiver_core.h"
#include <stdarg.h>

static int equal(const void *av, const void *bv, unsigned n) {
    const ar_u8 *a = av, *b = bv;
    while (n--) if (*a++ != *b++) return 0;
    return 1;
}
void ar_init(struct ar_state *s) { memset(s, 0, sizeof(*s)); }
ar_u8 ar_crc8(const ar_u8 *p, unsigned n) {
    unsigned crc = 255, i;
    while (n--) {
        crc ^= *p++;
        for (i = 0; i < 8; ++i) crc = ((crc << 1) ^ ((crc & 128) ? 0x2f : 0)) & 255;
    }
    return (ar_u8)(crc ^ 255);
}
int ar_crc_valid(unsigned channel, const ar_u8 *p) {
    static const ar_u8 fd[16] = {0xb4,0xef,0xf8,0x49,0x1e,0xe5,0xc2,0xc0,0x97,0x19,0x3c,0xc9,0xf1,0x98,0xd6,0x61};
    static const ar_u8 param[16] = {0xac,0xb3,0xab,0xeb,0x7a,0xe1,0x3b,0xf7,0x73,0xba,0x7c,0x9e,0x06,0x5f,0x02,0xd9};
    ar_u8 input[8];
    if (channel < AR_WHEELS || channel > AR_INERTIAL) return 0;
    memcpy(input, p + 1, 7);
    input[7] = channel == AR_WHEELS ? 0xac : channel == AR_ESP ? fd[p[1] & 15] :
               channel == AR_INERTIAL ? 0xaa : param[p[1] & 15];
    return ar_crc8(input, 8) == p[0];
}
static void accept(struct ar_channel *c, const ar_u8 *p, ar_u32 tick, ar_u64 ns) {
    if (c->seen) {
        unsigned step = ((p[1] & 15) - (c->data[1] & 15)) & 15;
        if (step) c->gap_mod16 += step - 1; /* Lower-bound modulo indicator, not total lost frames. */
    }
    memcpy(c->data, p, 8);
    c->source_tick = tick; c->observed_ns = ns; c->seen = 1; ++c->observations;
}
/* Return channel + 1 for each newly observed frame. */
int ar_if2(struct ar_state *s, const ar_u32 a[5], const ar_u32 b[5], ar_u64 ns) {
    ar_u8 p[8] = {0};
    unsigned channel, dlc;
    struct ar_channel *c;
    ++s->polls;
    /* A coherent intervening transaction distinguishes a new identical frame
     * (including a counter wrap) from repeatedly polling a frozen IF2 copy.
     * Changes in unused DATA bytes alone cannot clear this latch. */
    switch(a[1]) {
    case 0x84600000U: channel=AR_ALLRAD; break;
    case 0x997c0000U: channel=AR_SLOPE; break;
    default: channel=AR_COUNT;
    }
    if (a[0]==b[0] && a[1]==b[1] && a[2]==b[2] &&
        ((a[0]&0x8000) || !(a[2]&0x8000) || channel==AR_COUNT ||
         s->if2_target_active!=(int)channel+1)) s->if2_target_active=0;
    if (!equal(a,b,20)) { ++s->torn_if2; return 0; }
    dlc = a[2]&15;
    if ((a[0] & 0x00ff8000) != 0x003f0000 || (a[0] & 255) < 1 || (a[0] & 255) > 8 ||
        channel == AR_COUNT || !(a[2] & 0x8000) || !dlc || dlc>8 ||
        (channel==AR_ALLRAD && dlc!=4) || (channel==AR_SLOPE && dlc!=8)) {
        ++s->rejected_if2; return 0;
    }
    p[0] = (ar_u8)a[3]; p[1] = (ar_u8)(a[3] >> 8);
    p[2] = (ar_u8)(a[3] >> 16); p[3] = (ar_u8)(a[3] >> 24);
    if (channel == AR_ALLRAD && p[0] != 0) { ++s->rejected_if2; return 0; }
    if (dlc>4) {
        unsigned i;
        for (i=0;i<4;++i) p[4+i]=(ar_u8)(a[4]>>(i*8));
    }
    c = &s->channel[channel];
    if (s->if2_target_active == (int)channel+1 && c->seen && c->if2_dlc==dlc && equal(c->data,p,dlc)) {
        ++c->repeated; return 0;
    }
    s->if2_target_active=(int)channel+1;
    c->if2_dlc=dlc;
    accept(c,p,0,ns);
    return (int)channel+1;
}

static ar_u32 bits(const ar_u8 *p, unsigned start, unsigned width);

static void wheel_speeds(struct ar_state *s, const struct ar_channel *previous,
                         const struct ar_ram *frame, ar_u64 ns) {
    const struct ar_channel *parameters = &s->channel[AR_PARAMETERS];
    unsigned elapsed = frame->tick - previous->source_tick;
    unsigned teeth = parameters->data[2];
    unsigned circumference = bits(parameters->data,52,12);
    unsigned wheel;
    s->wheel_speed_valid = 0;
    /* M30 ticks measured against J5 in consecutive driving logs: 1 tick/ms.
       ESP_10 normally updates every 200 ms on this build. A missing update
       invalidates the interval. ESP_10 rolls from 1000 to zero. */
    if (!previous->seen || elapsed < 150 || elapsed > AR_WHEEL_TTL_MS ||
        !ar_fresh(previous,ns,AR_WHEEL_TTL_MS+50) ||
        !ar_fresh(parameters,ns,AR_PARAMETERS_TTL_MS) ||
        !teeth || teeth == 255 || !circumference || circumference >= 4093 ||
        bits(parameters->data,51,1)) return;
    for (wheel=0;wheel<4;++wheel) {
        unsigned before = bits(previous->data,16+10*wheel,10);
        unsigned after = bits(frame->promoted,16+10*wheel,10);
        unsigned delta, speed;
        if (before > 1000 || after > 1000 ||
            bits(previous->data,12+wheel,1) || bits(frame->promoted,12+wheel,1)) continue;
        delta = after >= before ? after-before : 1001+after-before;
        /* At the 250 ms limit, a complete extra lap would imply > 330 km/h
           for the observed Kodiaq calibration. Reject ambiguous parameters. */
        if (1001ULL * 3600U * circumference <= 330000ULL * 2U * teeth * elapsed)
            continue;
        speed = (unsigned)(((ar_u64)delta*3600*circumference + teeth*elapsed)/(2*teeth*elapsed));
        if (speed > 330000) continue;
        s->wheel_speed_milli[wheel] = speed;
        s->wheel_speed_valid |= 1U << wheel;
    }
}
int ar_ram_update(struct ar_state *s, unsigned id, const struct ar_ram *a, const struct ar_ram *b, ar_u64 ns) {
    struct ar_channel *c;
    if (id < AR_WHEELS || id > AR_INERTIAL) return 0;
    c = &s->channel[id];
    if (a->tick != b->tick || a->dlc != 8 || b->dlc != 8 ||
        !equal(a->pending,a->promoted,8) || !equal(a->pending,b->pending,8) ||
        !equal(a->promoted,b->promoted,8)) { ++s->torn_ram; return 0; }
    if (!ar_crc_valid(id,a->promoted)) { ++s->crc_failed; return 0; }
    if (!c->primed) {
        c->primed = 1; c->baseline_tick = a->tick; memcpy(c->baseline,a->promoted,8);
        return 0; /* Retained startup RAM is never advertised as fresh. */
    }
    if (a->tick == c->baseline_tick) return 0;
    if ((ar_u32)(a->tick - c->baseline_tick) > 0x7fffffffU) {
        c->primed = 0; c->seen = 0;
        if (id==AR_ESP || id==AR_INERTIAL || id==AR_WHEELS) ar_grade_reset(&s->grade);
        return 0;
    }
    c->baseline_tick = a->tick;
    if (id == AR_WHEELS) wheel_speeds(s,c,a,ns);
    if (id == AR_PARAMETERS && c->seen &&
        (c->data[2] != a->promoted[2] || bits(c->data,51,13) != bits(a->promoted,51,13)))
        s->wheel_speed_valid = 0;
    accept(c,a->promoted,a->tick,ns);
    if (id==AR_ESP || id==AR_INERTIAL) ar_grade_observe(s,id,ns);
    return 1;
}
int ar_m30_clock(struct ar_state *s, ar_u32 tick) {
    unsigned i;
    int reset = s->m30_primed && (ar_u32)(tick - s->m30_tick) > 0x7fffffffU;
    if (reset) {
        for (i = 0; i < AR_COUNT; ++i) { s->channel[i].primed = 0; s->channel[i].seen = 0; }
        ar_grade_reset(&s->grade);
        ++s->m30_resets;
    }
    s->m30_primed = 1; s->m30_tick = tick;
    return reset;
}
int ar_fresh(const struct ar_channel *c, ar_u64 ns, unsigned ttl_ms) {
    return c->seen && ns >= c->observed_ns && ns - c->observed_ns <= (ar_u64)ttl_ms * 1000000;
}
static ar_u32 bits(const ar_u8 *p, unsigned start, unsigned width) {
    ar_u32 n = 0; unsigned i;
    for (i = 0; i < width; ++i) n |= (ar_u32)((p[(start+i)/8] >> ((start+i)&7)) & 1) << i;
    return n;
}
struct writer { char *p; unsigned left; int failed; };
static void append(struct writer *w, const char *fmt, ...) {
    int n; va_list args;
    if (w->failed) return;
    va_start(args,fmt); n = vsnprintf(w->p,w->left,fmt,args); va_end(args);
    if (n < 0 || (unsigned)n >= w->left) { w->failed = 1; return; }
    w->p += n; w->left -= (unsigned)n;
}

static void signed_decimal(struct writer *w, int value, unsigned scale, unsigned places) {
    unsigned magnitude = (unsigned)(value < 0 ? -value : value);
    append(w,"%s%u.%0*u",value<0?"-":"",magnitude/scale,(int)places,magnitude%scale);
}
static void channel_meta(struct writer *w, const struct ar_channel *c, ar_u64 ns, int fresh,
                         unsigned dlc, int debug) {
    unsigned i;
    append(w,"\"seen\":%s,\"fresh\":%s,\"age_ms\":",c->seen?"true":"false",fresh?"true":"false");
    if (c->seen && ns >= c->observed_ns) append(w,"%llu",(ns-c->observed_ns)/1000000);
    else append(w,"null");
    append(w,",\"observations\":%u,\"last_source_tick_raw\":%u",c->observations,c->source_tick);
    if (debug) {
        append(w,",\"gap_mod16_min\":%u,\"last_dlc\":%u,\"last_payload_hex\":\"",
               c->gap_mod16,c->seen?dlc:0);
        if (c->seen) for (i=0;i<dlc;++i) append(w,"%02x",c->data[i]);
        append(w,"\"");
    }
}
int ar_json(const struct ar_state *s, char *out, unsigned cap, ar_u64 ns,
            ar_u64 started, ar_u32 seq, int pid, int running, int debug) {
    struct writer w = {out,cap,0}; unsigned i;
    const struct ar_channel *a=&s->channel[AR_ALLRAD], *p=&s->channel[AR_WHEELS];
    const struct ar_channel *e=&s->channel[AR_ESP], *t=&s->channel[AR_PARAMETERS];
    int af=running&&ar_fresh(a,ns,1000), pf=running&&ar_fresh(p,ns,250);
    const struct ar_channel *g=&s->channel[AR_SLOPE], *imu=&s->channel[AR_INERTIAL];
    int ef=running&&ar_fresh(e,ns,250), tf=running&&ar_fresh(t,ns,AR_PARAMETERS_TTL_MS);
    int gf=running&&ar_fresh(g,ns,AR_SLOPE_TTL_MS);
    int imuf=running&&ar_fresh(imu,ns,250);
#ifdef AWD_HOST
    const char *mode="simulation";
#else
    const char *mode="readonly_poll";
#endif
    append(&w,"{\"schema\":1,\"pid\":%d,\"started_monotonic_ms\":%llu,\"sequence\":%u,\"published_monotonic_ms\":%llu,\"running\":%s",
           pid,started/1000000,seq,ns/1000000,running?"true":"false");
    if (debug) append(&w,",\"capture_mode\":\"%s\",\"lossless\":false",mode);
    append(&w,",\"allrad\":{");
    channel_meta(&w,a,ns,af,4,debug);
    append(&w,",\"ttl_ms\":1000,\"nominal_command_percent\":");
    if (af&&a->data[2]<=250) append(&w,"%u.%u",a->data[2]*4/10,a->data[2]*4%10);
    else append(&w,"null");
    if (running && !af && a->seen && a->data[2]<=250)
        append(&w,",\"last_nominal_command_percent\":%u.%u",a->data[2]*4/10,a->data[2]*4%10);
    if (debug) {
        append(&w,",\"status_raw\":");
        if (af) append(&w,"%u",(a->data[1]>>4)&3); else append(&w,"null");
    }
    append(&w,"},\"wheels\":{");
    channel_meta(&w,p,ns,pf,8,debug);
    append(&w,",\"ttl_ms\":250");
    if (debug) {
        append(&w,",\"pulse_counts\":[");
        for(i=0;i<4;++i) { if(i)append(&w,","); if(pf)append(&w,"%u",bits(p->data,16+10*i,10));else append(&w,"null"); }
        append(&w,"],\"quality_raw\":[");
        for(i=0;i<4;++i) { if(i)append(&w,","); if(pf)append(&w,"%u",bits(p->data,12+i,1));else append(&w,"null"); }
        append(&w,"],\"order\":[\"front_left\",\"front_right\",\"rear_left\",\"rear_right\"]");
    }
    append(&w,",\"direction_raw\":[");
    for(i=0;i<4;++i) { if(i)append(&w,","); if(pf)append(&w,"%u",bits(p->data,56+2*i,2));else append(&w,"null"); }
    append(&w,"],\"speed_kmh\":[");
    for(i=0;i<4;++i) {
        unsigned v=s->wheel_speed_milli[i];
        if(i)append(&w,",");
        if(pf && tf && (s->wheel_speed_valid & (1U<<i))) append(&w,"%u.%03u",v/1000,v%1000);
        else append(&w,"null");
    }
    append(&w,"]},\"esp\":{");
    channel_meta(&w,e,ns,ef,8,debug);
    append(&w,",\"ttl_ms\":250,\"vehicle_speed_kmh\":");
    if(ef) { unsigned v=bits(e->data,32,16); if(v<=65532)append(&w,"%u.%02u",v/100,v%100);else append(&w,"null"); }
    else append(&w,"null");
    append(&w,",\"speed_quality_raw\":"); if(ef)append(&w,"%u",bits(e->data,55,1));else append(&w,"null");
    if (debug) {
        append(&w,",\"speed_qualifier_raw\":"); if(ef)append(&w,"%u",bits(e->data,25,3));else append(&w,"null");
    }
    {
        static const char *names[]={"abs_braking","asr_request","msr_request","ebv_intervention","eds_intervention","esp_intervention"};
        for(i=0;i<6;++i) { append(&w,",\"%s\":",names[i]); if(ef)append(&w,"%s",bits(e->data,56+i,1)?"true":"false");else append(&w,"null"); }
    }
    append(&w,"},\"parameters\":{"); channel_meta(&w,t,ns,tf,8,debug);
    append(&w,",\"ttl_ms\":3000");
    if (debug) {
        append(&w,",\"teeth_raw\":"); if(tf)append(&w,"%u",bits(t->data,16,8));else append(&w,"null");
        append(&w,",\"circumference_mm_raw\":"); if(tf)append(&w,"%u",bits(t->data,52,12));else append(&w,"null");
        append(&w,",\"circumference_quality_raw\":"); if(tf)append(&w,"%u",bits(t->data,51,1));else append(&w,"null");
    }
    append(&w,"},\"esp_inertial\":{"); channel_meta(&w,imu,ns,imuf,8,debug);
    append(&w,",\"ttl_ms\":250,\"lateral_g\":");
    if(imuf && !bits(imu->data,14,1) && imu->data[2]<=254)
        signed_decimal(&w,(int)imu->data[2]-127,100,2);
    else append(&w,"null");
    append(&w,",\"longitudinal_mps2\":");
    if(imuf && !bits(imu->data,13,1) && bits(imu->data,24,10)<=1021)
        signed_decimal(&w,((int)bits(imu->data,24,10)-512)*3125,100000,5);
    else append(&w,"null");
    append(&w,",\"yaw_rate_magnitude_deg_s\":");
    if(imuf && !bits(imu->data,12,1) && bits(imu->data,40,14)<=16382)
        signed_decimal(&w,(int)bits(imu->data,40,14),100,2);
    else append(&w,"null");
    if(imuf) append(&w,",\"yaw_sign_raw\":%u,\"yaw_quality_raw\":%u,\"lateral_quality_raw\":%u",
                    bits(imu->data,54,1),bits(imu->data,12,1),bits(imu->data,14,1));
    else append(&w,",\"yaw_sign_raw\":null,\"yaw_quality_raw\":null,\"lateral_quality_raw\":null");
    if (debug && imuf)
        append(&w,",\"longitudinal_quality_raw\":%u,\"standstill_raw\":%u",
               bits(imu->data,13,1),bits(imu->data,15,1));
    append(&w,"},\"slope\":{"); channel_meta(&w,g,ns,gf,8,debug);
    append(&w,",\"ttl_ms\":%u,\"grade_percent\":",AR_SLOPE_TTL_MS);
    int valid_slope = g->seen && !bits(g->data,12,1) && g->data[7]<=254;
    if (gf && valid_slope) signed_decimal(&w,(int)g->data[7]*8-1016,10,1);
    else append(&w,"null");
    if (running && !gf && valid_slope) {
        append(&w,",\"last_grade_percent\":");
        signed_decimal(&w,(int)g->data[7]*8-1016,10,1);
    }
    append(&w,"},");
    {
        const struct ar_grade *m=&s->grade;
        int seen=m->estimates && ns>=m->observed_ns;
        int fresh=seen && ef && imuf && m->valid && ns-m->observed_ns<=500000000ULL;
        append(&w,"\"moving_grade\":{\"seen\":%s,\"fresh\":%s,\"ttl_ms\":500,\"observations\":%u",
               seen?"true":"false",fresh?"true":"false",m->estimates);
        if (debug) append(&w,",\"matched\":%u",m->matched);
        append(&w,",\"age_ms\":");
        if (seen) append(&w,"%llu",(ns-m->observed_ns)/1000000);
        else append(&w,"null");
        append(&w,",\"sine_ppm\":");
        if (fresh) append(&w,"%d",m->sine_ppm);
        else append(&w,"null");
        append(&w,"}");
    }
    if (debug)
        append(&w,",\"stats\":{\"if2_polls\":%llu,\"torn_if2\":%llu,\"rejected_if2\":%llu,\"torn_ram\":%llu,\"crc_failed\":%llu,\"m30_resets\":%u,\"m30_tick_raw\":%u}",
               s->polls,s->torn_if2,s->rejected_if2,s->torn_ram,s->crc_failed,s->m30_resets,s->m30_tick);
    append(&w,"}\n");
    return w.failed ? -1 : (int)(w.p-out);
}
