package me.ag2s.umdlib.umd;


import androidx.annotation.NonNull;

import java.io.IOException;
import java.io.InputStream;

import me.ag2s.umdlib.domain.UmdBook;
import me.ag2s.umdlib.domain.UmdCover;
import me.ag2s.umdlib.domain.UmdHeader;
import me.ag2s.umdlib.tool.StreamReader;
import me.ag2s.umdlib.tool.UmdUtils;

/**
 * UMD格式的电子书解析
 * 格式规范参考：
 * http://blog.sina.com.cn/s/blog_7c8dc2d501018o5d.html
 * http://blog.sina.com.cn/s/blog_7c8dc2d501018o5l.html
 */
public class UmdReader {
    private static final int MAX_TOTAL_CONTENT_BYTES = 128 * 1024 * 1024;
    private static final int MAX_CHAPTER_OFFSETS_BYTES = 4 * 1024 * 1024;
    private static final int MAX_CHAPTER_COUNT = 1_000_000;
    private static final int MAX_SECTION_BYTES = 16 * 1024 * 1024;
    UmdBook book;
    InputStream inputStream;
    int _AdditionalCheckNumber;
    int _TotalContentLen;
    boolean end = false;


    public synchronized UmdBook read(InputStream inputStream) throws Exception {

        book = new UmdBook();
        this.inputStream = inputStream;
        StreamReader reader = new StreamReader(inputStream);
        UmdHeader umdHeader = new UmdHeader();
        book.setHeader(umdHeader);
        if (reader.readIntLe() != 0xde9a9b89) {
            throw new IOException("Wrong header");
        }
        short num1 = -1;
        int ch = reader.readByteOrEof();
        while (ch == 35) {
            //int num2=reader.readByte();
            short segType = reader.readShortLe();
            byte segFlag = reader.readByte();
            short len = (short) (reader.readUint8() - 5);
            if (len < 0) {
                throw new IOException("Invalid UMD section length: " + len);
            }

            //short length1 = reader.readByte();
            readSection(segType, segFlag, len, reader, umdHeader);

            if ((int) segType == 241 || (int) segType == 10) {
                segType = num1;
            }
            for (ch = reader.readByteOrEof(); ch == 36; ch = reader.readByteOrEof()) {
                //int num3 = reader.readByte();
                int additionalCheckNumber = reader.readIntLe();
                int length2 = (reader.readIntLe() - 9);
                if (length2 < 0) {
                    throw new IOException("Invalid UMD additional section length: " + length2);
                }
                readAdditionalSection(segType, additionalCheckNumber, length2, reader);
            }
            num1 = segType;

        }
        return book;

    }

    private void readAdditionalSection(short segType, int additionalCheckNumber, int length, StreamReader reader) throws Exception {
        switch (segType) {
            case 14:
            case 15:
                if (length < 0 || length > MAX_SECTION_BYTES) {
                    throw new IOException("Invalid UMD image section length: " + length);
                }
                reader.readBytes(length);
                break;
            case 129:
                if (length < 0 || length > MAX_SECTION_BYTES) {
                    throw new IOException("Invalid UMD section 129 length: " + length);
                }
                reader.readBytes(length);
                break;
            case 130:
                if (length < 0 || length > MAX_SECTION_BYTES) {
                    throw new IOException("Invalid UMD cover length: " + length);
                }
                //byte[] covers = reader.readBytes(length);
                book.setCover(new UmdCover(reader.readBytes(length)));
                //this._Book.Cover = BitmapImage.FromStream((Stream) new MemoryStream(reader.ReadBytes((int) length)));
                break;
            case 131:
                if (length < 0 || length > MAX_CHAPTER_OFFSETS_BYTES) {
                    throw new IOException("Invalid UMD chapter offset table length: " + length);
                }
                int offsetCount = length / 4;
                book.setNum(offsetCount);
                for (int i = 0; i < offsetCount; ++i) {
                    book.getChapters().addContentLength(reader.readIntLe());
                }
                int offsetRemainder = length % 4;
                if (offsetRemainder > 0) {
                    reader.readBytes(offsetRemainder);
                }
                break;
            case 132:
                if (this._AdditionalCheckNumber != additionalCheckNumber) {
                    if (length < 0 || length > MAX_SECTION_BYTES) {
                        throw new IOException("Invalid UMD compressed chunk length: " + length);
                    }
                    byte[] decompressed = UmdUtils.decompress(reader.readBytes(length));
                    if (book.getChapters().contents.size() + decompressed.length > MAX_TOTAL_CONTENT_BYTES) {
                        throw new IOException("UMD total content exceeds safe size limit");
                    }
                    book.getChapters().contents.write(decompressed);
                    book.getChapters().contents.flush();
                    break;
                } else {
                    int numChapters = book.getNum();
                    if (numChapters < 0 || numChapters > MAX_CHAPTER_COUNT) {
                        throw new IOException("Invalid UMD chapter count: " + numChapters);
                    }
                    if (length < 0 || length > MAX_SECTION_BYTES) {
                        throw new IOException("Invalid UMD chapter titles section length: " + length);
                    }
                    int consumed = 0;
                    for (int i = 0; i < numChapters; i++) {
                        if (consumed + 1 > length) {
                            throw new IOException("UMD chapter title section truncated");
                        }
                        short len = reader.readUint8();
                        consumed += 1;
                        if (consumed + len > length) {
                            throw new IOException("UMD chapter title exceeds section length");
                        }
                        byte[] title = reader.readBytes(len);
                        consumed += len;
                        book.getChapters().addTitle(title);
                    }
                    if (consumed < length) {
                        reader.readBytes(length - consumed);
                    }
                }
                break;
            default:
                if (length < 0 || length > MAX_SECTION_BYTES) {
                    throw new IOException("Invalid UMD unknown additional section length: " + length);
                }
                if (length > 0) {
                    reader.readBytes(length);
                }
                break;
        }
    }

    public void readSection(short segType, byte segFlag, short length, StreamReader reader, UmdHeader header) throws IOException {
        switch (segType) {
            case 1://umd文件头 DCTS_CMD_ID_VERSION
                header.setUmdType(reader.readByte());
                reader.readBytes(2);//Random 2
                break;
            case 2://文件标题 DCTS_CMD_ID_TITLE
                header.setTitle(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 3://作者
                header.setAuthor(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 4://年
                header.setYear(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 5://月
                header.setMonth(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 6://日
                header.setDay(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 7://小说类型
                header.setBookType(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 8://出版商
                header.setBookMan(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 9:// 零售商
                header.setShopKeeper(UmdUtils.unicodeBytesToString(reader.readBytes(length)));
                break;
            case 10://CONTENT ID
                reader.readHex(length);
                break;
            case 11:
                //内容长度 DCTS_CMD_ID_FILE_LENGTH
                _TotalContentLen = reader.readIntLe();
                book.getChapters().setTotalContentLen(_TotalContentLen);
                break;
            case 12://UMD文件结束
                end = true;
                reader.readIntLe();
                break;
            case 13:
                break;
            case 14:
                reader.readByte();
                break;
            case 15:
                reader.readBytes(length);
                break;
            case 129://正文
            case 131://章节偏移
                _AdditionalCheckNumber = reader.readIntLe();
                break;
            case 132://章节标题，正文
                _AdditionalCheckNumber = reader.readIntLe();
                break;
            case 130://封面（jpg）
                int num4 = reader.readByte();
                _AdditionalCheckNumber = reader.readIntLe();
                break;
            case 135://页面偏移（Page Offset）
                reader.readUint8();//fontSize 一字节 字体大小
                reader.readUint8();//screenWidth 屏幕宽度
                reader.readBytes(4);//BlockRandom 指向一个页面偏移数据块
                break;
            case 240://CDS KEY
                break;
            case 241://许可证(LICENCE KEY)
                reader.readHex(16);
                break;
            default:
                if (length > 0) {
                    byte[] numArray = reader.readBytes(length);
                }


        }
    }


    @Override
    @NonNull
    public String toString() {
        return "UmdReader{" +
                "book=" + book +
                '}';
    }
}
