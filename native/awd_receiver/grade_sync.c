#include "receiver_core.h"

enum { MAX_BRACKET_MS=300, MAX_SIDE_MS=175, FORCE_TTL_MS=250,
       STOP_MS=400, MIN_WINDOW_MS=750, MAX_WINDOW_MS=1200 };

/* Use the audited QNX unsigned 64-bit divide helper for both calculations. */
static __attribute__((noinline)) int quotient(ar_u64 magnitude, unsigned divisor) {
    return (int)(magnitude/divisor);
}

static void clear_window(struct ar_grade *g) {
    g->count=g->head=0;
    g->integral=g->direction=g->valid=0;
}

void ar_grade_reset(struct ar_grade *g) {
    clear_window(g);
    g->speed_head=g->speed_count=g->pending_head=g->pending_count=0;
    g->zero_active=g->stopped=0;
}

static void append_point(struct ar_grade *g, const struct ar_grade_force *f, int speed) {
    struct ar_grade_point point={f->tick,f->force,f->direction*speed};
    const struct ar_grade_point *first, *last;
    unsigned dt, duration;
    int residual, sine;
    ar_u64 magnitude;
    if (speed && !f->direction) {
        clear_window(g);
        return;
    }
    ++g->matched;
    if (g->count) {
        last=&g->window[(g->head+AR_GRADE_WINDOW-1)%AR_GRADE_WINDOW];
        dt=point.tick-last->tick;
        if (!dt) return;
        if (dt>400 || (f->direction && g->direction && f->direction!=g->direction)) clear_window(g);
        else g->integral+=(last->force+point.force)*(int)dt;
    }
    if (f->direction) g->direction=f->direction;
    while (g->count) {
        unsigned tail=(g->head+AR_GRADE_WINDOW-g->count)%AR_GRADE_WINDOW;
        first=&g->window[tail];
        if (g->count<AR_GRADE_WINDOW && point.tick-first->tick<=MAX_WINDOW_MS) break;
        last=&g->window[(tail+1)%AR_GRADE_WINDOW];
        g->integral-=(first->force+last->force)*(int)(last->tick-first->tick);
        --g->count;
    }
    g->window[g->head]=point;
    g->head=(g->head+1)%AR_GRADE_WINDOW;
    ++g->count;
    first=&g->window[(g->head+AR_GRADE_WINDOW-g->count)%AR_GRADE_WINDOW];
    duration=point.tick-first->tick;
    if (duration<MIN_WINDOW_MS) return;
    /* Force is in 1/32 m/s², velocity in 1/1000 km/h and time in ms.
       Residual / 576 gives the gravity contribution in mm/s. */
    residual=9*g->integral-160*(point.velocity-first->velocity);
    magnitude=(ar_u64)(residual<0 ? -residual : residual)*177039U;
    sine=quotient(magnitude,1000U*duration);
    g->valid=sine<720000;
    if (!g->valid) return;
    g->sine_ppm=residual<0 ? -sine : sine;
    g->observed_ns=f->observed_ns;
    ++g->estimates;
}

/* Return 1 for a match, 0 while waiting for a later speed, -1 for a broken bracket.
   Unsigned differences also handle a normal wrap of the M30 millisecond counter. */
static int interpolate(const struct ar_grade *g, ar_u32 tick, int *speed) {
    unsigned i;
    const struct ar_grade_speed *next, *prev;
    if (!g->speed_count) return 0;
    next=&g->speeds[(g->speed_head+AR_SPEED_HISTORY-1)%AR_SPEED_HISTORY];
    if (tick!=next->tick && tick-next->tick<=0x7fffffffU) return 0;
    for (i=1;i<=g->speed_count;++i) {
        unsigned offset, span;
        prev=&g->speeds[(g->speed_head+AR_SPEED_HISTORY-i)%AR_SPEED_HISTORY];
        if (prev->tick==tick) {
            *speed=prev->milli_kmh;
            return 1;
        }
        span=next->tick-prev->tick;
        offset=tick-prev->tick;
        if (offset<span) {
            int delta, change;
            if (span>MAX_BRACKET_MS || offset>MAX_SIDE_MS || span-offset>MAX_SIDE_MS) return -1;
            delta=(next->milli_kmh-prev->milli_kmh)*(int)offset;
            change=quotient((unsigned)(delta<0 ? -delta : delta),span);
            *speed=prev->milli_kmh+(delta<0 ? -change : change);
            return 1;
        }
        next=prev;
    }
    return -1;
}

static void consume_pending(struct ar_grade *g, ar_u64 ns) {
    while (g->pending_count) {
        const struct ar_grade_force *f=&g->pending[g->pending_head];
        int speed, match=-1;
        if (ns>=f->observed_ns && ns-f->observed_ns<=FORCE_TTL_MS*1000000ULL)
            match=interpolate(g,f->tick,&speed);
        if (!match) break;
        if (match>0) append_point(g,f,speed);
        g->pending_head=(g->pending_head+1)%AR_FORCE_PENDING;
        --g->pending_count;
    }
}

static void observe_speed(struct ar_grade *g, const struct ar_channel *c, ar_u64 ns) {
    int speed=c->data[4]+256*c->data[5];
    ar_u32 tick=c->source_tick;
    if (c->data[6]&0x80 || c->data[7]&0x3f || speed>33000) {
        ar_grade_reset(g);
        return;
    }
    if (g->speed_count) {
        ar_u32 last=g->speeds[(g->speed_head+AR_SPEED_HISTORY-1)%AR_SPEED_HISTORY].tick;
        if (tick-last>MAX_BRACKET_MS) ar_grade_reset(g);
    }
    if (!speed) {
        if (!g->zero_active) g->zero_since=tick;
        g->zero_active=1;
        if (!g->stopped && tick-g->zero_since>=STOP_MS) {
            clear_window(g);
            g->pending_count=0;
            g->stopped=1;
        }
    } else {
        g->zero_active=g->stopped=0;
    }
    g->speeds[g->speed_head]=(struct ar_grade_speed){tick,speed*10};
    g->speed_head=(g->speed_head+1)%AR_SPEED_HISTORY;
    if (g->speed_count<AR_SPEED_HISTORY) ++g->speed_count;
    if (!g->stopped) consume_pending(g,ns);
}

static int rear_direction(const struct ar_channel *wheels, ar_u32 tick, ar_u64 ns) {
    unsigned left=(wheels->data[7]>>4)&3, right=wheels->data[7]>>6;
    if (!ar_fresh(wheels,ns,250) || left!=right ||
        (tick-wheels->source_tick>250 && wheels->source_tick-tick>250)) return 0;
    return left==0 ? 1 : left==1 ? -1 : 0;
}

void ar_grade_observe(struct ar_state *s, unsigned channel, ar_u64 ns) {
    struct ar_grade *g=&s->grade;
    const struct ar_channel *c=&s->channel[channel];
    int raw;
    if (channel==AR_ESP) {
        observe_speed(g,c,ns);
        return;
    }
    if (channel!=AR_INERTIAL) return;
    raw=c->data[3]+256*(c->data[4]&3);
    if (c->data[1]&0x20 || raw>1021) {
        clear_window(g);
        g->pending_count=0;
        return;
    }
    if (g->stopped || !g->speed_count || !ar_fresh(&s->channel[AR_ESP],ns,250)) return;
    if (g->pending_count==AR_FORCE_PENDING) {
        clear_window(g);
        g->pending_count=0;
    }
    g->pending[(g->pending_head+g->pending_count)%AR_FORCE_PENDING]=
        (struct ar_grade_force){ns,c->source_tick,raw-512,rear_direction(&s->channel[AR_WHEELS],c->source_tick,ns)};
    ++g->pending_count;
    consume_pending(g,ns);
}
