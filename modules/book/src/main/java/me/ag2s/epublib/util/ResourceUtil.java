package me.ag2s.epublib.util;

import org.w3c.dom.Document;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.UnsupportedEncodingException;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilder;

import me.ag2s.epublib.Constants;
import me.ag2s.epublib.domain.MediaType;
import me.ag2s.epublib.domain.MediaTypes;
import me.ag2s.epublib.domain.Resource;
import me.ag2s.epublib.epub.EpubProcessorSupport;

/**
 * Various resource utility methods
 *
 * @author paul
 */
public class ResourceUtil {
    /**
     * 快速创建HTML类型的Resource
     *
     * @param title 章节的标题
     * @param txt   章节的正文
     * @param model html模板
     * @return 返回Resource
     */
    public static Resource createChapterResource(String title, String txt, String model, String href) {
        String safeOriTitle = StringUtil.escapeXml(title == null ? "" : title);
        String formattedTitle = safeOriTitle.replaceFirst("\\s+", "</span><br />");
        if (formattedTitle.contains("</span>")) {
            formattedTitle = "<span class=\"chapter-sequence-number\">" + formattedTitle;
        }
        String formattedContent = StringUtil.formatHtml(txt == null ? "" : txt);
        java.util.Map<String, String> values = new java.util.HashMap<>();
        values.put("title", formattedTitle);
        values.put("ori_title", safeOriTitle);
        values.put("content", formattedContent);
        String html = replacePlaceholdersSinglePass(model, values);
        return new Resource(html.getBytes(java.nio.charset.StandardCharsets.UTF_8), href);
    }

    public static Resource createPublicResource(String name, String author, String intro, String kind, String wordCount, String model, String href) {
        java.util.Map<String, String> values = new java.util.HashMap<>();
        values.put("name", StringUtil.escapeXml(name == null ? "" : name));
        values.put("author", StringUtil.escapeXml(author == null ? "" : author));
        values.put("kind", StringUtil.escapeXml(kind == null ? "" : kind));
        values.put("wordCount", StringUtil.escapeXml(wordCount == null ? "" : wordCount));
        values.put("intro", StringUtil.formatHtml(intro == null ? "" : intro));
        String html = replacePlaceholdersSinglePass(model, values);
        return new Resource(html.getBytes(java.nio.charset.StandardCharsets.UTF_8), href);
    }

    private static final java.util.regex.Pattern PLACEHOLDER_PATTERN =
            java.util.regex.Pattern.compile("\\{([a-zA-Z_][a-zA-Z0-9_]*)\\}");

    private static String replacePlaceholdersSinglePass(String template, java.util.Map<String, String> values) {
        if (template == null) {
            return "";
        }
        java.util.regex.Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String replacement = values.get(matcher.group(1));
            if (replacement != null) {
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
            } else {
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(matcher.group(0)));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * 快速从File创建Resource
     *
     * @param file File
     * @return Resource
     * @throws IOException IOException
     */

    @SuppressWarnings("unused")
    public static Resource createResource(File file) throws IOException {
        if (file == null) {
            return null;
        }
        MediaType mediaType = MediaTypes.determineMediaType(file.getName());
        byte[] data;
        try (FileInputStream input = new FileInputStream(file)) {
            data = IOUtil.toByteArray(input);
        }
        return new Resource(data, mediaType);
    }

    /**
     * RFC-3986 percent decoding that preserves literal '+' and tolerates bare '%'.
     */
    public static String decodeHref(String raw) {
        if (raw == null || raw.indexOf('%') < 0) {
            return raw;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '%' && i + 2 < raw.length()) {
                int hi = Character.digit(raw.charAt(i + 1), 16);
                int lo = Character.digit(raw.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) | lo);
                    i += 2;
                    continue;
                }
            }
            String piece;
            if (Character.isHighSurrogate(c) && i + 1 < raw.length() && Character.isLowSurrogate(raw.charAt(i + 1))) {
                piece = raw.substring(i, i + 2);
                i++;
            } else {
                piece = String.valueOf(c);
            }
            byte[] encoded = piece.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            out.write(encoded, 0, encoded.length);
        }
        return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }


    /**
     * 创建一个只带标题的HTMl类型的Resource,常用于封面页，大卷页
     *
     * @param title v
     * @param href  v
     * @return a resource with as contents a html page with the given title.
     */
    @SuppressWarnings("unused")
    public static Resource createResource(String title, String href) {
        String content =
                "<html><head><title>" + title + "</title></head><body><h1>" + title
                        + "</h1></body></html>";
        return new Resource(null, content.getBytes(), href, MediaTypes.XHTML,
                Constants.CHARACTER_ENCODING);
    }

    /**
     * Creates a resource out of the given zipEntry and zipInputStream.
     *
     * @param name           v
     * @param zipInputStream v
     * @return a resource created out of the given zipEntry and zipInputStream.
     * @throws IOException v
     */
    public static Resource createResource(String name,
                                          ZipInputStream zipInputStream) throws IOException {
        return new Resource(zipInputStream, name);

    }

    public static Resource createResource(String name,
                                          InputStream zipInputStream) throws IOException {
        return new Resource(zipInputStream, name);

    }

    /**
     * Converts a given string from given input character encoding to the requested output character encoding.
     *
     * @param inputEncoding  v
     * @param outputEncoding v
     * @param input          v
     * @return the string from given input character encoding converted to the requested output character encoding.
     * @throws UnsupportedEncodingException v
     */
    @SuppressWarnings("unused")
    public static byte[] recode(String inputEncoding, String outputEncoding,
                                byte[] input) throws UnsupportedEncodingException {
        return new String(input, inputEncoding).getBytes(outputEncoding);
    }

    /**
     * Gets the contents of the Resource as an InputSource in a null-safe manner.
     */
    @SuppressWarnings("unused")
    public static InputSource getInputSource(Resource resource)
            throws IOException {
        if (resource == null) {
            return null;
        }
        Reader reader = resource.getReader();
        if (reader == null) {
            return null;
        }
        return new InputSource(reader);
    }


    /**
     * Reads parses the xml therein and returns the result as a Document
     */
    public static Document getAsDocument(Resource resource)
            throws SAXException, IOException {
        return getAsDocument(resource,
                EpubProcessorSupport.createDocumentBuilder());
    }

    /**
     * Reads the given resources inputstream, parses the xml therein and returns the result as a Document
     *
     * @param resource        v
     * @param documentBuilder v
     * @return the document created from the given resource
     * @throws UnsupportedEncodingException v
     * @throws SAXException                 v
     * @throws IOException                  v
     */
    public static Document getAsDocument(Resource resource,
                                         DocumentBuilder documentBuilder)
            throws UnsupportedEncodingException, SAXException, IOException {
        InputSource inputSource = getInputSource(resource);
        if (inputSource == null) {
            return null;
        }
        return documentBuilder.parse(inputSource);
    }
}
