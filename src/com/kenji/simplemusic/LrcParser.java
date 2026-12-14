package com.kenji.simplemusic;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * LRC 歌词解析：支持 [mm:ss]、[mm:ss.xx]、[mm:ss.xxx]、一行多个时间戳、[offset:毫秒]。
 * 没有时间戳的纯文本歌词也认：整份按行返回，timeMs=-1，界面静态展示、手动滚动。
 * 编码先严格按 UTF-8 解码，失败则回退 GB18030 / GBK（国内老歌词文件常见）。
 */
public class LrcParser {

    public static class Line {
        public final long timeMs;
        public final String text;

        public Line(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    public static List<Line> parse(File file) {
        List<Line> result = new ArrayList<Line>();
        if (file == null) {
            return result;
        }
        byte[] data;
        try {
            data = readAll(file);
        } catch (IOException e) {
            return result;
        }
        if (data.length == 0) {
            return result;
        }
        String content = decode(data);
        if (content == null) {
            return result;
        }
        // 去掉 BOM
        if (content.length() > 0 && content.charAt(0) == '\uFEFF') {
            content = content.substring(1);
        }
        long offset = 0;
        List<Line> plain = new ArrayList<Line>();
        String[] rows = content.split("\r\n|\r|\n");
        for (int i = 0; i < rows.length; i++) {
            String row = rows[i];
            List<Long> times = new ArrayList<Long>();
            int pos = 0;
            while (pos < row.length() && row.charAt(pos) == '[') {
                int end = row.indexOf(']', pos);
                if (end < 0) {
                    break;
                }
                String tag = row.substring(pos + 1, end).trim();
                Long t = parseTimeTag(tag);
                if (t != null) {
                    times.add(t);
                } else if (tag.toLowerCase().startsWith("offset:")) {
                    try {
                        offset = Long.parseLong(tag.substring(7).trim());
                    } catch (NumberFormatException e) {
                        offset = 0;
                    }
                }
                pos = end + 1;
            }
            if (times.size() == 0) {
                // 无时间戳行：先按纯文本歌词收集（去掉 [ti:] 等元信息标签行）
                String plainText = row.substring(pos).trim();
                if (pos == 0 || plainText.length() > 0) {
                    plain.add(new Line(-1, plainText));
                }
                continue;
            }
            String text = row.substring(pos).trim();
            for (int j = 0; j < times.size(); j++) {
                result.add(new Line(times.get(j).longValue(), text));
            }
        }
        if (result.size() == 0) {
            // 整份文件没有时间戳：纯文本歌词，去掉首尾空行后整份展示
            int start = 0;
            int end = plain.size();
            while (start < end && plain.get(start).text.length() == 0) {
                start++;
            }
            while (end > start && plain.get(end - 1).text.length() == 0) {
                end--;
            }
            return new ArrayList<Line>(plain.subList(start, end));
        }
        Collections.sort(result, new Comparator<Line>() {
            public int compare(Line a, Line b) {
                if (a.timeMs < b.timeMs) return -1;
                if (a.timeMs > b.timeMs) return 1;
                return 0;
            }
        });
        if (offset != 0) {
            List<Line> shifted = new ArrayList<Line>(result.size());
            for (int i = 0; i < result.size(); i++) {
                Line l = result.get(i);
                long t = l.timeMs - offset;
                if (t < 0) t = 0;
                shifted.add(new Line(t, l.text));
            }
            result = shifted;
        }
        return result;
    }

    /** 解析 "mm:ss" / "mm:ss.xx" / "mm:ss.xxx"，不是时间戳返回 null。 */
    private static Long parseTimeTag(String tag) {
        int colon = tag.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String minPart = tag.substring(0, colon);
        String secPart = tag.substring(colon + 1);
        // 分钟部分必须是纯数字，否则是 [ti:]、[ar:] 等元信息标签
        for (int i = 0; i < minPart.length(); i++) {
            if (!Character.isDigit(minPart.charAt(i))) {
                return null;
            }
        }
        try {
            long min = Long.parseLong(minPart);
            double sec = Double.parseDouble(secPart);
            if (sec < 0 || sec >= 60) {
                return null;
            }
            return Long.valueOf(min * 60000L + (long) (sec * 1000.0));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static byte[] readAll(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 1024 * 1024) {
                    break; // 歌词文件超过 1MB 基本不正常，截断保护
                }
            }
            return out.toByteArray();
        } finally {
            try { in.close(); } catch (IOException e) { }
        }
    }

    private static String decode(byte[] data) {
        String s = decodeStrict(data, "UTF-8");
        if (s != null) {
            return s;
        }
        s = decodeStrict(data, "GB18030");
        if (s != null) {
            return s;
        }
        s = decodeStrict(data, "GBK");
        if (s != null) {
            return s;
        }
        try {
            return new String(data, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private static String decodeStrict(byte[] data, String charsetName) {
        try {
            Charset cs = Charset.forName(charsetName);
            CharsetDecoder decoder = cs.newDecoder();
            decoder.onMalformedInput(CodingErrorAction.REPORT);
            decoder.onUnmappableCharacter(CodingErrorAction.REPORT);
            CharBuffer cb = decoder.decode(ByteBuffer.wrap(data));
            return cb.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
