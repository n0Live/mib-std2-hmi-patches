/* Standalone J5 receiver. Device mappings are const volatile; no MMIO stores.
 * Output protocol uses two slots, avoiding rename/link on QNX flat /dev/shmem.
 */
#include "qnx_abi.h"
#include "receiver_core.h"

#define RAM_PHYS 0x80500000U
#define RAM_LEN 0x000e0000U
#ifndef AR_LOG_LIMIT
#define AR_LOG_LIMIT 1048576U
#endif
#define STATE_CAP 4096U
#ifndef AWD_WATCHDOG_SECONDS
#define AWD_WATCHDOG_SECONDS 12
#endif
static volatile int stop_signal;
static struct ar_state state;
static char snapshot[STATE_CAP];
#ifndef AWD_HOST
static const ar_u32 objects[AR_COUNT]={0,0x80557d04,0x80559964,0x8055aa70,0x80558a38};
static const ar_u32 vtables[AR_COUNT]={0,0x8059ff1c,0x8059ff5c,0x8059ff3c,0x8059fefc};
static const volatile ar_u8 *ram;
static const volatile ar_u32 *can_if2;
static const volatile ar_u32 *header;
static const volatile ar_u32 *code;
#endif
static const ar_u32 ids[AR_COUNT]={0x118,0x116,0xfd,0x65d,0x101,0x65f};
static int log_fd=-1;
static int debug;
static unsigned log_slot,log_bytes;
static const char *output_prefix;

static int starts(const char *s,const char *p) { while(*p) if(*s++!=*p++)return 0; return 1; }
static int valid_prefix(const char *p) {
    const char *name=NULL;
    if(starts(p,"/tmp/"))name=p+sizeof("/tmp/")-1;
    else if(starts(p,"/dev/shmem/"))name=p+sizeof("/dev/shmem/")-1;
    else if(starts(p,"/net/imx6/dev/shmem/"))name=p+sizeof("/net/imx6/dev/shmem/")-1;
    if(!name || !*name || strlen(p)>200)return 0;
    for(;*name;++name)if(!((*name>='a'&&*name<='z') || (*name>='A'&&*name<='Z') ||
                          (*name>='0'&&*name<='9') || *name=='_' || *name=='-'))return 0;
    return 1;
}
static int path(char out[256],const char *suffix) {
    int n=snprintf(out,256,"%s-%s",output_prefix,suffix);
    return n>0 && n<256;
}
static int write_all(int fd,const char *p,unsigned n) {
    while(n) { ssize_t done=write(fd,p,n); if(done<=0)return -1; p+=done; n-=(unsigned)done; }
    return 0;
}
static int file_write(const char *suffix,const char *data,unsigned n,int exclusive) {
    char name[256]; int fd,result;
    if(!path(name,suffix))return -1;
    fd=open(name,O_WRONLY|O_CREAT|(exclusive?O_EXCL:O_TRUNC),0600);
    if(fd<0)return -1;
    result=write_all(fd,data,n);
    if(close(fd)!=0)result=-1;
    if(result && exclusive)unlink(name); /* This process created the exclusive file. */
    return result;
}
static int file_exists(const char *suffix) {
    char name[256]; int fd;
    if(!path(name,suffix))return 0;
    fd=open(name,O_RDONLY);
    if(fd<0)return 0;
    close(fd); return 1;
}
static void file_remove(const char *suffix) { char name[256]; if(path(name,suffix))unlink(name); }
static void diagnostic(const char *text) { write_all(2,text,(unsigned)strlen(text)); }
static int monotonic(ar_u64 *value) {
    struct timespec t;
    if(clock_gettime(CLOCK_MONOTONIC,&t)!=0 || t.tv_sec<0 || t.tv_nsec<0 || t.tv_nsec>=1000000000L)return -1;
    *value=(ar_u64)t.tv_sec*1000000000ULL+(unsigned long)t.tv_nsec;
    return 0;
}
static void sleep_us(unsigned us) {
    struct timespec t;
    t.tv_sec=(long)(us/1000000); t.tv_nsec=(long)(us%1000000)*1000;
    nanosleep(&t,NULL);
}
static void request_stop(int n) { (void)n; stop_signal=1; }
static int publish(ar_u64 now,ar_u64 began,ar_u32 sequence,int running) {
    int n=ar_json(&state,snapshot,sizeof(snapshot),now,began,sequence,getpid(),running,debug);
    if(n<0)return -1;
    return file_write(sequence&1?"state-1.json":"state-0.json",snapshot,(unsigned)n,0);
}
static int log_open(void) {
    char name[256];
    if(!path(name,log_slot?"events-1.ndjson":"events-0.ndjson"))return -1;
    log_fd=open(name,O_WRONLY|O_CREAT|O_TRUNC,0600); log_bytes=0;
    return log_fd<0?-1:0;
}
static int log_event(unsigned channel,ar_u64 now) {
    char line[320],hex[17]; unsigned i,dlc=state.channel[channel].if2_dlc;
    if(!dlc)dlc=8;
    struct ar_channel *c=&state.channel[channel]; int n;
    for(i=0;i<dlc;++i)snprintf(hex+i*2,3,"%02x",c->data[i]);
    n=snprintf(line,sizeof(line),"{\"observed_monotonic_ns\":%llu,\"id\":%u,\"source\":\"%s\",\"source_tick_raw\":%u,\"payload_hex\":\"%s\",\"observation\":%u}\n",
               now,ids[channel],c->if2_dlc?"if2_poll":"m30_ram",c->source_tick,hex,c->observations);
    if(n<=0 || (unsigned)n>=sizeof(line))return -1;
    if(log_bytes+(unsigned)n>AR_LOG_LIMIT) {
        if(close(log_fd)!=0)return -1;
        log_fd=-1; log_slot^=1;
        if(log_open()!=0)return -1;
    }
    if(write_all(log_fd,line,(unsigned)n)!=0)return -1;
    log_bytes+=(unsigned)n; return 0;
}
static void record_event(unsigned channel, ar_u64 now) {
    if (log_fd < 0 || log_event(channel, now) == 0) return;
    if (log_fd >= 0) close(log_fd);
    log_fd = -1;
    diagnostic("Event logging unavailable; receiver continues.\n");
}
#ifndef AWD_HOST
static ar_u32 ram_word(ar_u32 address) { return *(const volatile ar_u32 *)(ram+address-RAM_PHYS); }
static int inertial_available(void) {
    return ram_word(objects[AR_INERTIAL])==vtables[AR_INERTIAL] &&
           ram_word(objects[AR_INERTIAL]+0x40)==ids[AR_INERTIAL];
}
static int profile(void) {
    unsigned i;
    if(header[0]!=0x174a5a3b || header[1]!=0xffe8 || code[0]!=0x4ff0e92d || code[2]!=0xf8df4607 ||
       ram_word(0x805d0e74)!=0x481cc000 || ram_word(0x805d0e78)!=0x481d0000 || ram_word(0x805d0e7c)!=1)return -1;
    for(i=AR_WHEELS;i<=AR_PARAMETERS;++i)
        if(ram_word(objects[i])!=vtables[i] || ram_word(objects[i]+0x40)!=ids[i])return -1;
    return 0;
}
static int map_memory(void) {
    uintptr_t r,h,c,io;
    if(ThreadCtl(1,NULL)!=0)return -1;
    r=mmap_device_io(RAM_LEN,RAM_PHYS);
    if(r==(uintptr_t)-1)return -1;
    ram=(const volatile ar_u8 *)r;
    h=mmap_device_io(24,0x87f00000ULL); c=mmap_device_io(24,0x803de698ULL);
    if(h==(uintptr_t)-1 || c==(uintptr_t)-1)return -1;
    header=(const volatile ar_u32 *)h; code=(const volatile ar_u32 *)c;
    if(profile()!=0)return -1; /* No CAN register is read until all RAM guards pass. */
    io=mmap_device_io(24,0x481cc120ULL);
    if(io==(uintptr_t)-1)return -1;
    can_if2=(const volatile ar_u32 *)io; return 0;
}
static void sample_if2(ar_u32 out[5]) {
    out[0]=can_if2[0]; out[1]=can_if2[2]; out[2]=can_if2[3]; out[3]=can_if2[4]; out[4]=can_if2[5];
}
static void sample_ram(unsigned channel,struct ar_ram *out) {
    const volatile ar_u8 *o=ram+objects[channel]-RAM_PHYS; unsigned i;
    out->tick=*(const volatile ar_u32 *)(o+0x38);
    out->dlc=o[0x7f];
    if(o[0x46]!=out->dlc)out->dlc=0;
    for(i=0;i<8;++i)out->pending[i]=o[0x47+i];
    for(i=0;i<8;++i)out->promoted[i]=o[0x80+i];
    if(out->tick!=*(const volatile ar_u32 *)(o+0x38))out->dlc=0;
}
#else
/* Host-only device simulator; these functions are absent from the ARM artifact. */
static ar_u64 sim_began;
static ar_u32 sim_ms(void) {
    ar_u64 now=0; unsigned freeze=0,reset=0;
    const char *text=getenv("AWD_SIM_FREEZE_MS");
    monotonic(&now);if(text)freeze=(unsigned)strtoul(text,NULL,10);
    text=getenv("AWD_SIM_RESET_MS");if(text)reset=(unsigned)strtoul(text,NULL,10);
    if(freeze && now-sim_began>(ar_u64)freeze*1000000)return freeze;
    if(reset && now-sim_began>=(ar_u64)reset*1000000)return (ar_u32)((now-sim_began)/1000000)-reset;
    return (ar_u32)((now-sim_began)/1000000);
}
static int profile(void) { return getenv("AWD_SIM_BAD_PROFILE")?-1:0; }
static int inertial_available(void) { return 1; }
static int map_memory(void) { monotonic(&sim_began);return profile(); }
static ar_u32 ram_word(ar_u32 address) { (void)address;return sim_ms(); }
static void sample_if2(ar_u32 out[5]) {
    ar_u32 n=sim_ms()/100;
    out[0]=0x003f0001;out[1]=0x84600000;out[2]=0xb404;
    out[3]=0x10000000 | ((n%64)<<16) | ((n&15)<<8);out[4]=0;
}
static void sample_ram(unsigned channel,struct ar_ram *out) {
    static const ar_u8 esp[8]={0x23,0xd4,0x1f,0x80,0,0,1,0};
    static const ar_u8 parameters[8]={0x19,0x33,0x2b,0x1a,0,0x40,0x82,0x89};
    static const ar_u8 inertial[8]={0xca,0x01,0x7a,0x06,0xa2,0x00,0x40,0x00};
    unsigned i; ar_u32 step=sim_ms()/20;
    out->tick=step*20;out->dlc=8;
    if(channel==AR_ESP)memcpy(out->promoted,esp,8);
    else if(channel==AR_PARAMETERS)memcpy(out->promoted,parameters,8);
    else if(channel==AR_INERTIAL)memcpy(out->promoted,inertial,8);
    else {
        ar_u64 packed=0;ar_u8 crc_input[8];
        out->promoted[1]=(ar_u8)(step&15);
        for(i=0;i<4;++i)packed|=(ar_u64)((step*3+i)%1000)<<(16+10*i);
        packed|=(ar_u64)out->promoted[1]<<8;
        for(i=0;i<8;++i)out->promoted[i]=(ar_u8)(packed>>(8*i));
        memcpy(crc_input,out->promoted+1,7);crc_input[7]=0xac;
        out->promoted[0]=ar_crc8(crc_input,8);
    }
    memcpy(out->pending,out->promoted,8);
}
#endif
static int self_test(void) {
    ar_u64 before,after; char name[256],data[4]={0}; int fd,result=0;
    static const ar_u8 vector[9]={'1','2','3','4','5','6','7','8','9'};
    if(monotonic(&before)!=0 || ar_crc8(vector,9)!=0xdf)return 2;
    sleep_us(5000);
    if(monotonic(&after)!=0 || after<before)return 3;
    if(file_write("selftest.tmp","ok\n",3,1)!=0)return 4;
    if(!path(name,"selftest.tmp"))return 5;
    fd=open(name,O_RDONLY);
    if(fd<0)return 6;
    if(read(fd,data,3)!=3 || data[0]!='o' || data[1]!='k' || data[2]!='\n')result=7;
    if(close(fd)!=0)result=8;
    file_remove("selftest.tmp");
    if(result)return result;
    ar_init(&state);
    debug = 1;
    if(publish(after,before,0,0)!=0 || publish(after,before,1,0)!=0)return 9;
    {
        static const char pass[]="PASS ABI clock files JSON CRC; no device mappings\n";
        return file_write("selftest.txt",pass,sizeof(pass)-1,0)==0?0:10;
    }
}
static int claim(void) {
    char text[80]; int n=snprintf(text,sizeof(text),"%d\nawd-receiver-v1\n",getpid());
    if(n<0 || (unsigned)n>=sizeof(text))return -1;
    return file_write("pid",text,(unsigned)n,1);
}
static int run(unsigned duration) {
    ar_u64 now=0,began=0,last,next_publish,next_guard,until,last_inertial_log=0,next_watchdog;
    ar_u32 seq=0,round=0;
    int result=0; unsigned i;
    signal(SIGALRM,SIG_DFL);
    alarm(AWD_WATCHDOG_SECONDS);
    if(claim()!=0) { diagnostic("STOP: output pid marker already exists or cannot be created.\n"); return 20; }
    signal(SIGHUP,SIG_IGN);
    ar_init(&state);
    if(monotonic(&began)!=0 || ar_crc8((const ar_u8 *)"123456789",9)!=0xdf) { result=21; goto cleanup; }
    now=last=began;
    if(file_exists("stop"))goto cleanup;
    if(map_memory()!=0) { diagnostic("STOP: I/O permission, mapping or verified-build RAM guard failed.\n");result=22;goto cleanup; }
    if(debug && log_open()!=0) diagnostic("Event logging unavailable; receiver continues.\n");
    signal(SIGINT,request_stop); signal(SIGTERM,request_stop);
    if(publish(now,began,seq++,1)!=0) { result=24;goto cleanup; }
    next_publish=now+100000000ULL;next_guard=next_watchdog=now+1000000000ULL;
    while(!stop_signal) {
        ar_u32 a[5],b[5]; unsigned batch=0;
        if(monotonic(&now)!=0 || now<last) { result=25;break; }
#ifdef AWD_HOST
        if(getenv("AWD_SIM_STALL") && now-began>=300000000ULL)
            for(;;) sleep_us(1000000);
#endif
        last=now;
        if(duration && now-began>=(ar_u64)duration*1000000000ULL)break;
        if(now>=next_guard) {
            if(profile()!=0) { result=26;break; }
            next_guard=now+1000000000ULL;
        }
        if(ar_m30_clock(&state,ram_word(0x805cf29c))) {
            diagnostic("STOP: M30 clock moved backwards; device reads stopped.\n");
            result=28;break;
        }
        for(i=AR_WHEELS;i<=AR_INERTIAL;++i) {
            struct ar_ram ra,rb;
            if(i==AR_INERTIAL && !inertial_available()) continue;
            sample_ram(i,&ra);sample_ram(i,&rb);
            if(monotonic(&now)!=0) { result=25;break; }
            if(!ar_ram_update(&state,i,&ra,&rb,now) || log_fd<0) continue;
            if(i==AR_INERTIAL) {
                if(last_inertial_log && now-last_inertial_log<100000000ULL) continue;
                last_inertial_log=now;
            }
            record_event(i,now);
        }
        if(result)break;
        until=now+1000000ULL; /* At most ~1 ms work, then 2..4 ms sleep with jitter. */
        do {
            sample_if2(a);sample_if2(b);
            int event=ar_if2(&state,a,b,now);
            if(event) {
                if(monotonic(&now)!=0) { result=25;break; }
                state.channel[event-1].observed_ns=now;
                record_event((unsigned)(event-1),now);
            }
            if((++batch&31)==0 && monotonic(&now)!=0) { result=25;break; }
        } while(now<until && !stop_signal);
        if(result)break;
        if(monotonic(&now)!=0) { result=25;break; }
        if(now>=next_publish) {
            if(publish(now,began,seq++,1)!=0) { result=24;break; }
            /* Only successful publication can extend this process's deadline. */
            if(now>=next_watchdog) {
                alarm(AWD_WATCHDOG_SECONDS);
                next_watchdog=now+1000000000ULL;
            }
            next_publish=now+100000000ULL;
            if(file_exists("stop"))break;
        }
        ++round;
        sleep_us(2000+((round*1103515245U+12345U)>>16)%2001);
    }
cleanup:
    if(log_fd>=0) { close(log_fd);log_fd=-1; }
    if(monotonic(&now)==0) {
        /* Both slots are explicitly stopped; stale useful values become null. */
        publish(now,began,seq++,0);publish(now,began,seq++,0);
    }
    file_remove("pid");file_remove("stop");
    diagnostic(result?"STOP: receiver failed.\n":"Receiver stopped.\n");
    alarm(0);
    return result;
}
int main(int argc,char **argv) {
    unsigned duration=0; int result;
    if(argc<3 || argc>4) { diagnostic("Usage: awd-receiver --self-test|--run|--run-debug|--stop PREFIX [SECONDS]\n");return 1; }
    output_prefix=argv[2];
    if(!valid_prefix(output_prefix)) {
        diagnostic("STOP: output prefix must be inside temporary shared memory.\n");return 1;
    }
    if(!strcmp(argv[1],"--stop"))return file_write("stop","stop\n",5,0)==0?0:1;
    if(!strcmp(argv[1],"--self-test")) {
        if(file_exists("pid")) { diagnostic("STOP: self-test cannot overwrite a receiver's state.\n");return 20; }
        result=self_test();diagnostic(result?"Self-test failed; no device mappings made.\n":"Self-test passed; no device mappings made.\n");return result;
    }
    debug = !strcmp(argv[1],"--run-debug");
    if(debug || !strcmp(argv[1],"--run")) {
        char *end=NULL;
        if(argc==4) { unsigned long n=strtoul(argv[3],&end,10);if(!argv[3][0] || *end || n>86400)return 1;duration=(unsigned)n; }
        return run(duration);
    }
    return 1;
}
