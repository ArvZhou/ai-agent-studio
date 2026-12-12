package com.agentstudio.file.parser;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileProperties;
import org.springframework.stereotype.Component;

/**
 * Images are not OCR'ed here. Dimensions and format are extracted, and the raw image
 * is attached to the user message as multimodal content, so a vision capable model
 * can understand it directly.
 */
@Component
public class ImageDocumentParser implements DocumentParser {

    @Override
    public boolean supports(FileKind kind) {
        return kind == FileKind.IMAGE;
    }

    @Override
    public ParseResult parse(Path path, FileProperties properties) throws Exception {
        try {
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null) {
                return ParseResult.empty("图片 · 无法读取尺寸（格式可能不受支持）");
            }
            int width = image.getWidth();
            int height = image.getHeight();
            String format = formatName(path);
            long size = Files.size(path);
            String text = "图片文件：%s，尺寸 %dx%d，大小 %.1f KB。图片内容已作为多模态输入附在消息中。"
                    .formatted(format, width, height, size / 1024.0);
            String summary = "图片 · %dx%d · %s".formatted(width, height, format);
            return new ParseResult(text, summary, width, height);
        }
        catch (Exception e) {
            return new ParseResult("", "图片解析失败：" + e.getMessage(), null, null);
        }
    }

    private static String formatName(Path path) {
        String name = path.getFileName().toString().toLowerCase();
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toUpperCase() : "IMAGE";
    }
}
