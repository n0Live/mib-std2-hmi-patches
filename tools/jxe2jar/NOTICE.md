# jxe2jar

The build uses this Python converter to turn the head unit's IBM J9 ROM image
(`MIBHMI.jxe`) into a temporary `MIBHMI.jar` for compilation.

These files come from `tools/jxe2jar` in mib-std2-kombibridge. That version is
based on the Python 3 converter derived from
[moradek/jxe2jar](https://github.com/moradek/jxe2jar) and
[andrewleech/jxe2jar](https://github.com/andrewleech/jxe2jar).
The source project's notice reports that it found no upstream license file.
The included `constpool.py` carries the fix for decoding J9 long slots that
contain field or method references. This converter handles the byte order of
numeric constants and reconstructs class metadata as it writes the JAR.

For standalone conversion, install bitstring 4.x and run:

```sh
python tools/jxe2jar/jxe2jar.py /path/to/MIBHMI.jxe /path/to/MIBHMI.jar
```
