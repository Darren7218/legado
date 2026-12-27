package me.ag2s.umdlib.tool;


import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

public class StreamReader {
    private static final int MAX_SECTION_BYTES = 16 * 1024 * 1024;
    private final InputStream is;

    public long getOffset() {
        return offset;
    }

    public void setOffset(long offset) {
        this.offset = offset;
    }

    public long getSize() {
        return size;
    }

    public void setSize(long size) {
        this.size = size;
    }

    private long offset;
    private long size;

    private void incCount(int value) {
        int temp = (int) (offset + value);
        if (temp < 0) {
            temp = Integer.MAX_VALUE;
        }
        offset = temp;
    }

    public StreamReader(InputStream inputStream) throws IOException {
        this.is = inputStream;
        //this.size=inputStream.getChannel().size();
    }

    private void readFully(byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int r = is.read(b, off, b.length - off);
            if (r < 0) {
                throw new EOFException("Unexpected EOF in UMD stream");
            }
            off += r;
        }
        incCount(b.length);
    }

    public int readByteOrEof() throws IOException {
        int r = is.read();
        if (r >= 0) {
            incCount(1);
        }
        return r;
    }

    public short readUint8() throws IOException {
        byte[] b = new byte[1];
        readFully(b);
        return (short) ((b[0] & 0xFF));

    }

    public byte readByte() throws IOException {
        byte[] b = new byte[1];
        readFully(b);
        return b[0];
    }

    public byte[] readBytes(int len) throws IOException {
        if (len < 0) {
            throw new IllegalArgumentException("Length must >= 0: " + len);
        }
        if (len == 0) {
            return new byte[0];
        }
        if (len > MAX_SECTION_BYTES) {
            throw new IOException("UMD section too large: " + len);
        }
        byte[] b = new byte[len];
        readFully(b);
        return b;
    }

    public String readHex(int len) throws IOException {
        if (len < 1) {
            throw new IllegalArgumentException("Length must > 0: " + len);
        }
        if (len > MAX_SECTION_BYTES) {
            throw new IOException("UMD hex section too large: " + len);
        }
        byte[] b = new byte[len];
        readFully(b);
        return UmdUtils.toHex(b);
    }

    public short readShort() throws IOException {
        byte[] b = new byte[2];
        readFully(b);
        short x = (short) (((b[0] & 0xFF) << 8) | ((b[1] & 0xFF) << 0));
        return x;
    }

    public short readShortLe() throws IOException {
        byte[] b = new byte[2];
        readFully(b);
        short x = (short) (((b[1] & 0xFF) << 8) | ((b[0] & 0xFF) << 0));
        return x;
    }

    public int readInt() throws IOException {
        byte[] b = new byte[4];
        readFully(b);
        int x = ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) |
                ((b[2] & 0xFF) << 8) | ((b[3] & 0xFF) << 0);
        return x;
    }

    public int readIntLe() throws IOException {
        byte[] b = new byte[4];
        readFully(b);
        int x = ((b[3] & 0xFF) << 24) | ((b[2] & 0xFF) << 16) |
                ((b[1] & 0xFF) << 8) | ((b[0] & 0xFF) << 0);
        return x;
    }

    public void skip(int len) throws IOException {
        readBytes(len);
    }


    public byte[] read(byte[] b) throws IOException {
        readFully(b);
        return b;
    }

    public byte[] read(byte[] b, int off, int len) throws IOException {
        if (len < 0 || off < 0 || off > b.length - len) {
            throw new IndexOutOfBoundsException();
        }
        int total = 0;
        while (total < len) {
            int r = is.read(b, off + total, len - total);
            if (r < 0) {
                throw new EOFException("Unexpected EOF in UMD stream");
            }
            total += r;
        }
        incCount(total);
        return b;
    }


}
