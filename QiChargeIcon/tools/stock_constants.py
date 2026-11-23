"""Read legacy JVM constant pools and locate constants lost by jxe2jar."""

import struct


OPERAND_SIZE = {
    **dict.fromkeys((16, 18, 21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169, 188), 1),
    **dict.fromkeys((*range(153, 169), 17, 19, 20, 132, *range(178, 185),
                     187, 189, 192, 193, 198, 199), 2),
    197: 3,
    **dict.fromkeys((185, 186, 200, 201), 4),
}


def u2(data, offset):
    return struct.unpack_from(">H", data, offset)[0]


def constant_pool(data):
    count = u2(data, 8)
    offset = 10
    index = 1
    names = {}
    numbers = {}
    while index < count:
        tag = data[offset]
        payload = offset + 1
        if tag == 1:
            size = u2(data, payload)
            names[index] = data[payload + 2:payload + 2 + size].decode("utf-8", "replace")
            offset = payload + 2 + size
        elif tag in (3, 4, 5, 6):
            size = 8 if tag in (5, 6) else 4
            numbers[index] = (payload, bytes(data[payload:payload + size]))
            offset = payload + size
            if size == 8:
                index += 1
        elif tag in (7, 8, 16):
            offset = payload + 2
        elif tag in (9, 10, 11, 12, 18):
            offset = payload + 4
        elif tag == 15:
            offset = payload + 3
        else:
            raise ValueError(f"Unexpected constant-pool tag {tag}")
        index += 1
    return names, numbers, offset


def member_attributes(data, offset, names):
    count = u2(data, offset + 6)
    offset += 8
    attributes = []
    for _ in range(count):
        name, size = struct.unpack_from(">HI", data, offset)
        offset += 6
        attributes.append((names[name], data[offset:offset + size]))
        offset += size
    return attributes, offset


def literal_references(code):
    offset = 0
    while offset < len(code):
        opcode = code[offset]
        if opcode == 18:  # ldc
            yield code[offset + 1]
        elif opcode in (19, 20):  # ldc_w, ldc2_w
            yield u2(code, offset + 1)

        if opcode == 170:  # tableswitch
            start = (offset + 4) & ~3
            low, high = struct.unpack_from(">ii", code, start + 4)
            offset = start + 12 + 4 * (high - low + 1)
        elif opcode == 171:  # lookupswitch
            start = (offset + 4) & ~3
            pairs = struct.unpack_from(">i", code, start + 4)[0]
            offset = start + 8 + 8 * pairs
        elif opcode == 196:  # wide
            offset += 6 if code[offset + 1] == 132 else 4
        else:
            offset += 1 + OPERAND_SIZE.get(opcode, 0)


def lost_constants(data):
    names, numbers, offset = constant_pool(data)
    offset += 6
    offset += 2 + 2 * u2(data, offset)  # interfaces
    field_count = u2(data, offset)
    offset += 2
    for _ in range(field_count):
        _, offset = member_attributes(data, offset, names)

    method_count = u2(data, offset)
    offset += 2
    references = set()
    lost = set()
    for _ in range(method_count):
        name, descriptor = struct.unpack_from(">HH", data, offset + 2)
        attributes, offset = member_attributes(data, offset, names)
        for attribute, body in attributes:
            if attribute != "Code":
                continue
            size = struct.unpack_from(">I", body, 4)[0]
            for index in literal_references(body[8:8 + size]):
                references.add(index)
                if index in numbers:
                    payload, raw = numbers[index]
                    if data[payload - 1] == 3 and raw == bytes(4):
                        lost.add(names[name] + names[descriptor])

    for index in numbers.keys() - references:
        payload, raw = numbers[index]
        if raw != bytes(4):
            value = struct.unpack("<i", raw)[0] if data[payload - 1] == 3 else raw.hex()
            lost.add(f"orphan={value}")
    return lost
