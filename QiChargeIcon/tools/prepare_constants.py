"""Verify shadow constants against MIBHMI.jar without byte swapping."""

from pathlib import Path
import struct
import sys
from zipfile import ZipFile

from stock_constants import constant_pool, member_attributes, literal_references, u2


def referenced_numbers(data):
    names, numbers, offset = constant_pool(data)
    offset += 6
    offset += 2 + 2 * u2(data, offset)
    count = u2(data, offset)
    offset += 2
    for _ in range(count):
        _, offset = member_attributes(data, offset, names)
    count = u2(data, offset)
    offset += 2
    result = set()
    for _ in range(count):
        attributes, offset = member_attributes(data, offset, names)
        for name, body in attributes:
            if name != "Code":
                continue
            size = struct.unpack_from(">I", body, 4)[0]
            for index in literal_references(body[8:8 + size]):
                if index in numbers:
                    position, raw = numbers[index]
                    result.add((data[position - 1], raw))
    return result


def verify_constants(stock, compiled):
    missing = referenced_numbers(stock) - referenced_numbers(compiled)
    # javac uses immediate instructions for small ints and 0/1 long constants.
    missing = {(tag, raw) for tag, raw in missing
               if not (tag == 3 and -32768 <= struct.unpack(">i", raw)[0] <= 32767)
               and not (tag == 5 and struct.unpack(">q", raw)[0] in (0, 1))}
    if missing:
        raise ValueError(f"Missing firmware constants: {sorted((tag, raw.hex()) for tag, raw in missing)}")


def main(firmware, classes):
    with ZipFile(firmware) as archive:
        for path in sorted(Path(classes).rglob("*.class")):
            entry = path.relative_to(classes).as_posix()
            if entry in archive.namelist():
                verify_constants(archive.read(entry), path.read_bytes())
    print("QiChargeIcon constants match MIBHMI.jar")


if __name__ == "__main__":
    main(*sys.argv[1:])
