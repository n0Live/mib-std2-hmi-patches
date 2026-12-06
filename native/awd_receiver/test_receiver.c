#include "qnx_abi.h"
#include "receiver_core.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static void frame(struct ar_ram *s,ar_u32 tick) {
    static const ar_u8 esp[8]={0x23,0xd4,0x1f,0x80,0,0,1,0};
    memset(s,0,sizeof(*s));s->tick=tick;s->dlc=8;
    memcpy(s->pending,esp,8);memcpy(s->promoted,esp,8);
}

static void wheel_frame(struct ar_ram *frame, ar_u32 tick, unsigned fl) {
    ar_u8 crc_input[8] = {0};
    memset(frame,0,sizeof(*frame));
    frame->tick=tick;frame->dlc=8;
    frame->pending[2]=(ar_u8)fl;
    frame->pending[3]=(ar_u8)(fl>>8);
    memcpy(crc_input,frame->pending+1,7);
    crc_input[7]=0xac;
    frame->pending[0]=ar_crc8(crc_input,8);
    memcpy(frame->promoted,frame->pending,8);
}

static void test_offroad(void) {
    struct ar_state state;
    struct ar_ram wheels;
    char json[4096];
    static const ar_u8 calibration[8]={0xfe,0x38,0x2b,0x1a,0x00,0x40,0x82,0x89};
    struct ar_ram parameters={100,8,{0},{0}};
    ar_u32 down[5]={0x003f0001,0x997c0000,0xb408,0x00002000,0x7b39ffe0};
    ar_u32 up[5]={0x003f0001,0x997c0000,0xb408,0x00002000,0x8339ffe0};
    ar_init(&state);
    {
        ar_u32 w[5]={0x003f0001,0x84200000,0xb406,0x01020304,0x0506};
        assert(!ar_if2(&state,w,w,10));
        w[1]=0xd7f00072; assert(!ar_if2(&state,w,w,12));
        w[1]=0x8e580000; assert(!ar_if2(&state,w,w,13));
    }
    memcpy(parameters.pending,calibration,8);
    memcpy(parameters.promoted,calibration,8);
    assert(!ar_ram_update(&state,AR_PARAMETERS,&parameters,&parameters,100000000));
    ++parameters.tick;
    assert(ar_ram_update(&state,AR_PARAMETERS,&parameters,&parameters,101000000));
    wheel_frame(&wheels,200,900);
    assert(!ar_ram_update(&state,AR_WHEELS,&wheels,&wheels,200000000));
    wheel_frame(&wheels,400,975);
    assert(ar_ram_update(&state,AR_WHEELS,&wheels,&wheels,400000000));
    assert(!state.wheel_speed_valid);
    wheel_frame(&wheels,600,50);
    assert(ar_ram_update(&state,AR_WHEELS,&wheels,&wheels,600000000));
    assert(state.wheel_speed_valid==15 && state.wheel_speed_milli[0]==34995);
    assert(ar_if2(&state,down,down,601000000)==AR_SLOPE+1);
    assert(!ar_if2(&state,down,down,602000000));
    assert(ar_json(&state,json,sizeof(json),602000000,0,1,1,1,0)>0);
    assert(strstr(json,"\"grade_percent\":-3.2"));
    assert(strstr(json,"\"speed_kmh\":[34.995,0.000,0.000,0.000]"));
    assert(ar_if2(&state,up,up,603000000)==AR_SLOPE+1);
    assert(ar_json(&state,json,sizeof(json),604000000,0,2,1,1,0)>0);
    assert(strstr(json,"\"grade_percent\":3.2"));
    wheel_frame(&wheels,1000,200); /* One missed retained RAM update. */
    assert(ar_ram_update(&state,AR_WHEELS,&wheels,&wheels,1000000000));
    assert(!state.wheel_speed_valid);
    assert(ar_json(&state,json,sizeof(json),3700000000ULL,0,3,1,1,0)>0);
    assert(strstr(json,"\"grade_percent\":null"));
    assert(strstr(json,"\"last_grade_percent\":3.2"));
}
static void test_core(void) {
    struct ar_state s;struct ar_ram a,b;
    ar_u32 x[5]={0x003f0001,0x84600000,0xb404,0x103f0300,0}, y[5];
    char out[4096];int n;
    assert(ar_crc8((const ar_u8 *)"123456789",9)==0xdf);
    ar_init(&s);frame(&a,100);b=a;
    assert(ar_crc_valid(AR_ESP,a.pending));
    assert(!ar_ram_update(&s,AR_ESP,&a,&b,1000000)); /* Startup retained state. */
    assert(!s.channel[AR_ESP].seen);
    a.tick=b.tick=101;
    assert(ar_ram_update(&s,AR_ESP,&a,&b,2000000));
    assert(ar_fresh(&s.channel[AR_ESP],252000000,250));
    assert(!ar_fresh(&s.channel[AR_ESP],252000001,250));
    assert(!ar_ram_update(&s,AR_ESP,&a,&b,300000000));
    assert(s.channel[AR_ESP].observed_ns==2000000);
    a.tick=b.tick=102;a.pending[6]^=1;a.promoted[6]^=1;b=a;
    assert(!ar_ram_update(&s,AR_ESP,&a,&b,300000000));
    assert(s.crc_failed==1);
    frame(&a,103);b=a;b.promoted[4]^=1;
    assert(!ar_ram_update(&s,AR_ESP,&a,&b,300000000));assert(s.torn_ram==1);
    memcpy(y,x,sizeof(x));assert(ar_if2(&s,x,y,500000000));
    assert(!ar_if2(&s,x,y,1500000000));
    assert(s.channel[AR_ALLRAD].observed_ns==500000000); /* Held IF2 cannot renew freshness. */
    n=ar_json(&s,out,sizeof(out),600000000,0,7,123,1,1);assert(n>0);
    assert(strstr(out,"\"nominal_command_percent\":25.2"));
    assert(strstr(out,"\"last_dlc\":4,\"last_payload_hex\":\"00033f10\""));
    assert(strstr(out,"\"speed_kmh\":[null,null,null,null]"));
    assert(ar_json(&s,out,8,600000000,0,7,123,1,1)==-1);
    n=ar_json(&s,out,sizeof(out),2000000000,0,8,123,1,0);assert(n>0);
    assert(strstr(out,"\"nominal_command_percent\":null"));
    x[3]=y[3]=0x10fe0400;assert(ar_if2(&s,x,y,2000000001));
    ar_json(&s,out,sizeof(out),2000000002,0,9,123,1,0);
    assert(strstr(out,"\"nominal_command_percent\":null"));
    y[4]^=1;assert(!ar_if2(&s,x,y,2000000003));assert(s.torn_if2==1);
    ar_m30_clock(&s,0xfffffff0);assert(!ar_m30_clock(&s,10));
    ar_m30_clock(&s,5000);assert(ar_m30_clock(&s,1));assert(!s.channel[AR_ALLRAD].seen);
    {
        ar_u32 same[5]={0x003f0001,0x84600000,0xb404,0x103f0300,0};
        ar_u32 idle[5]={0x003f0002,0x80000000,0x1400,0,0};
        ar_init(&s);
        assert(ar_if2(&s,same,same,1));
        assert(!ar_if2(&s,same,same,2));
        assert(!ar_if2(&s,idle,idle,3));
        assert(ar_if2(&s,same,same,4));
        assert(s.channel[AR_ALLRAD].observations==2);
        assert(s.channel[AR_ALLRAD].observed_ns==4);
    }
    puts("core: CRC, priming, coherence, held-data freshness, TTL, JSON bounds, reset/wrap PASS");
}
static int replay(void) {
    struct ar_state s;char line[256];unsigned index,a[5],b[5],n=0;
    ar_init(&s);
    while(fgets(line,sizeof(line),stdin)) {
        if(sscanf(line,"%x %x %x %x %x %x %x %x %x %x %x",&index,&a[0],&a[1],&a[2],&a[3],&a[4],&b[0],&b[1],&b[2],&b[3],&b[4])!=11)return 1;
        if(index!=n++)return 2;
        ar_if2(&s,a,b,(ar_u64)n*1000000); /* Synthetic time for test replay only. */
    }
    printf("{\"rows\":%u,\"accepted\":%u,\"slope\":%u,\"held_repeats\":%u,\"torn\":%llu}\n",
        n,s.channel[AR_ALLRAD].observations,s.channel[AR_SLOPE].observations,s.channel[AR_ALLRAD].repeated,s.torn_if2);
    return 0;
}
static void test_grade_sync(void) {
    struct ar_state s;
    struct ar_channel *speed=&s.channel[AR_ESP], *imu=&s.channel[AR_INERTIAL], *wheel=&s.channel[AR_WHEELS];
    char out[4096];
    unsigned i;
    ar_init(&s);
    for (i=0;i<=13;++i) {
        ar_u32 tick=0xfffffed3U+i*100;
        ar_u64 ns=(1000+i*100)*1000000ULL;
        unsigned velocity=1200-36*i; /* 1 m/s² deceleration, in 0.01 km/h. */
        speed->seen=wheel->seen=imu->seen=1;
        speed->observed_ns=wheel->observed_ns=ns;
        speed->source_tick=wheel->source_tick=tick;
        speed->data[4]=(ar_u8)velocity;
        speed->data[5]=(ar_u8)(velocity>>8);
        ar_grade_observe(&s,AR_ESP,ns);
        if (i==13) break;
        imu->source_tick=tick+35;
        imu->observed_ns=ns+35000000ULL;
        imu->data[3]=240; imu->data[4]=1; /* -0.5 m/s² with +0.5 from gravity. */
        ar_grade_observe(&s,AR_INERTIAL,imu->observed_ns);
        assert(s.grade.pending_count==1);
    }
    assert(s.grade.valid && s.grade.matched==13 && s.grade.sine_ppm>50960 && s.grade.sine_ppm<51010);
    assert(ar_json(&s,out,sizeof(out),2300000000ULL,0,1,1,1,1)>0);
    assert(strstr(out,"\"sine_ppm\":509"));
    assert(ar_json(&s,out,sizeof(out),3000000000ULL,0,1,1,1,1)>0);
    assert(strstr(out,"\"sine_ppm\":null"));
    speed->source_tick+=20;
    speed->data[7]=1;
    ar_grade_observe(&s,AR_ESP,2320000000ULL);
    assert(!s.grade.valid && !s.grade.count && !s.grade.pending_count);
    assert(!s.grade.speed_count);
    puts("grade: bracketing, signed acceleration, M30 wrap, expiry and ABS reset PASS");
}

int main(int argc,char **argv) {
    if(argc==2&&!strcmp(argv[1],"--replay"))return replay();
    test_core();test_offroad();test_grade_sync();return 0;
}
