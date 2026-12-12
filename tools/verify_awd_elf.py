"""Audit the receiver against the supplied real QNX libc, including stripped ELF.

The link-only stub is not a runtime dependency path and must not be packaged.
This audit verifies symbol availability/ELF compatibility, not execution on QNX.
"""
import argparse
import hashlib
import json
from pathlib import Path
from elftools.elf.elffile import ELFFile
from awd_inputs import native_source_hash

LIBC_SHA='bb2d030fb7ecb409e2f61cb66e6fa88c0d584515f62a29d767801288f98d1f7d'


def dynamic(elf):
    return next(s for s in elf.iter_segments() if s['p_type']=='PT_DYNAMIC')


def audit(program,libc):
    raw=program.read_bytes()
    if hashlib.sha256(libc.read_bytes()).hexdigest()!=LIBC_SHA:
        raise ValueError('Different J5 libc build')
    with program.open('rb') as handle,libc.open('rb') as real_handle:
        elf,real=ELFFile(handle),ELFFile(real_handle)
        assert elf.elfclass==32 and elf.little_endian and elf['e_machine']=='EM_ARM'
        assert elf['e_type']=='ET_EXEC' and elf['e_ident']['EI_OSABI']=='ELFOSABI_SYSV'
        interp=next(s.get_interp_name() for s in elf.iter_segments() if s['p_type']=='PT_INTERP')
        assert interp=='/usr/lib/ldqnx.so.2'
        dyn=dynamic(elf)
        needed=[t.needed for t in dyn.iter_tags() if t.entry.d_tag=='DT_NEEDED']
        assert needed==['libc.so.3']
        tags={t.entry.d_tag for t in dyn.iter_tags()}
        assert 'DT_HASH' in tags and not tags.intersection({'DT_GNU_HASH','DT_RELR','DT_RELRSZ','DT_RELA','DT_RELASZ'})
        exported={s.name for s in dynamic(real).iter_symbols() if s['st_shndx']!='SHN_UNDEF' and s['st_info']['bind'] in ('STB_GLOBAL','STB_WEAK')}
        imports=sorted(s.name for s in dyn.iter_symbols() if s.name and s['st_shndx']=='SHN_UNDEF')
        assert set(imports)<=exported,sorted(set(imports)-exported)
        assert not set(imports).intersection({'system','popen','execve','MsgSend','out32','out16','out8'})
        relocations=[]
        for section in elf.iter_sections():
            if section['sh_type'] in ('SHT_REL','SHT_RELA') and section['sh_flags']&2:
                for entry in section.iter_relocations():
                    relocations.append(entry['r_info_type'])
        assert set(relocations)<={21,22,23},set(relocations) # GLOB_DAT/JUMP_SLOT/RELATIVE
        loads=[s for s in elf.iter_segments() if s['p_type']=='PT_LOAD']
        assert any(s['p_flags']&1 and s['p_vaddr']<=elf['e_entry']<s['p_vaddr']+s['p_memsz'] for s in loads)
        assert not any(s['p_flags']&3==3 for s in loads),'Writable executable segment'
        for s in loads:
            assert s['p_offset']%4096==s['p_vaddr']%4096
        assert len(raw)<131072
        assert b'AWD_SIM_' not in raw and b'"simulation"' not in raw
        return dict(file=str(program),sha256=hashlib.sha256(raw).hexdigest(),bytes=len(raw),
                    source_sha256=native_source_hash(Path(__file__).resolve().parents[1]),
                    architecture='ARMv7 little endian, soft float',interpreter=interp,
                    needed=needed,imports=imports,libc_sha256=LIBC_SHA,
                    relocation_types=sorted(set(relocations)),entry=hex(elf['e_entry']),
                    runtime_tested=False,hardware_access='read-only CAN0 IF2 and verified M30 RAM',
                    note='ELF/import audit and host tests are not a QNX runtime test.')


def main():
    parser=argparse.ArgumentParser(__doc__)
    parser.add_argument('program',type=Path)
    parser.add_argument('libc',type=Path)
    parser.add_argument('--manifest',type=Path)
    args=parser.parse_args()
    result=audit(args.program,args.libc)
    text=json.dumps(result,indent=2)+'\n'
    if args.manifest:args.manifest.write_text(text,encoding='utf-8')
    print(text)


if __name__=='__main__':main()
