#!/usr/bin/env python3
"""Generate fixed-capacity 32-bit DIB icon resources for research PE compiler."""
import pathlib, struct, sys
def generate():
    images=[]
    for n in (16,32,48,256):
        pixels=bytearray()
        for y in range(n):
            for x in range(n):
                pixels.extend(((x*13+y*7)%256,(y*11+x*3)%256,(x*5+y*17)%256,255))
        mask=bytes(((n+31)//32)*4*n)
        data=struct.pack("<IiiHHIIiiII",40,n,n*2,1,32,0,len(pixels)+len(mask),0,0,0,0)+pixels+mask
        images.append((n,data))
    offset=6+16*len(images)
    header=bytearray(struct.pack("<HHH",0,1,len(images)))
    for n,data in images:
        header.extend(struct.pack("<BBBBHHII",n%256,n%256,0,0,1,32,len(data),offset))
        offset+=len(data)
    return bytes(header)+b"".join(data for _,data in images)
if __name__=="__main__":
    pathlib.Path(sys.argv[1]).write_bytes(generate())
