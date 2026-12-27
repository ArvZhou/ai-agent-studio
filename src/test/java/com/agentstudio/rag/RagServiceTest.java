package com.agentstudio.rag;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void indexThenSearchReturnsRelevantChunk() {
        RagService service = service(false);
        RagService.IndexResult result = service.index("基金入门",
                "基金是一种集合投资工具，投资者共享收益并共同承担风险。");
        assertTrue(result.chunks() >= 1);

        List<RetrievedChunk> hits = service.search("基金的风险是什么", 3);
        assertFalse(hits.isEmpty());
        assertTrue(hits.get(0).text().contains("基金"));
        assertTrue(hits.get(0).metadata().containsKey("source"));
    }

    @Test
    void retrieveContextFormatsSourceAndScore() {
        RagService service = service(false);
        service.index("新能源板块", "新能源板块近期关注度较高，主要包括光伏、风电与储能。");

        String context = service.retrieveContext("新能源");
        assertTrue(context.contains("知识库检索结果"));
        assertTrue(context.contains("新能源板块"));
    }

    @Test
    void persistsAndReloadsFromDisk() {
        Path dataFile = tempDir.resolve("vectorstore.json");
        RagService first = serviceWithFile(dataFile, true);
        first.index("内存管理", "JVM 堆内存分为新生代和老年代。");
        assertEquals(1, first.search("堆内存", 2).size());

        RagService second = serviceWithFile(dataFile, true);
        second.init();
        List<RetrievedChunk> reloaded = second.search("堆内存", 2);
        assertFalse(reloaded.isEmpty());
        assertTrue(reloaded.get(0).text().contains("堆内存"));
    }

    @Test
    void disabledServiceIgnoresIndexAndSearch() {
        RagProperties properties = new RagProperties();
        properties.setEnabled(false);
        properties.setDataFile(tempDir.resolve("disabled.json").toString());
        RagService service = new RagService(properties, new HashEmbeddingModel(properties));
        service.init();

        assertEquals(0, service.index("x", "任意内容").chunks());
        assertTrue(service.search("任意", 2).isEmpty());
    }

    private RagService service(boolean persist) {
        return serviceWithFile(tempDir.resolve("vs.json"), persist);
    }

    private RagService serviceWithFile(Path dataFile, boolean persist) {
        RagProperties properties = new RagProperties();
        properties.setEnabled(true);
        properties.setPersist(persist);
        properties.setDataFile(dataFile.toString());
        properties.setTopK(3);
        RagService service = new RagService(properties, new HashEmbeddingModel(properties));
        service.init();
        return service;
    }
}
