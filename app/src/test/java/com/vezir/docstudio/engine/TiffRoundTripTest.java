package com.vezir.docstudio.engine;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class TiffRoundTripTest {

    @Test
    public void inMemoryWriterRoundTripsThroughTiffReader() throws Exception {
        byte[] g1 = new byte[]{0x10, 0x20, 0x30, 0x40};
        byte[] g2 = new byte[]{0x50, 0x60, 0x70};
        byte[] tiffBytes = TiffWriter.writeMultiPage(Arrays.asList(
                new TiffWriter.Page(g1, 2480, 3508, 300, 300),
                new TiffWriter.Page(g2, 1654, 2339, 200, 200)
        ));

        File tmp = File.createTempFile("tiff_rt_mem_", ".tif");
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(tiffBytes);
            }
            List<TiffReader.TiffPageInfo> infos = TiffReader.readPageInfosFromFile(tmp);
            assertEquals(2, infos.size());
            assertEquals(2480, infos.get(0).widthPx);
            assertEquals(3508, infos.get(0).heightPx);
            assertEquals(300f, infos.get(0).dpiX, 0.1f);
            assertEquals(1654, infos.get(1).widthPx);
            assertEquals(2339, infos.get(1).heightPx);
            assertEquals(200f, infos.get(1).dpiY, 0.1f);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    @Test
    public void streamingWriterRoundTripsThreePagesThroughTiffReader() throws Exception {
        File tmp = File.createTempFile("tiff_rt_stream_", ".tif");
        try {
            try (TiffWriter.StreamingWriter writer = new TiffWriter.StreamingWriter(tmp)) {
                writer.addPage(new TiffWriter.Page(new byte[]{0x01, 0x02}, 1000, 1400, 150, 150));
                writer.addPage(new TiffWriter.Page(new byte[]{0x03, 0x04, 0x05}, 2480, 3508, 300, 300));
                writer.addPage(new TiffWriter.Page(new byte[]{0x06}, 3508, 2480, 300, 300));
                assertEquals(3, writer.getPageCount());
            }

            List<TiffReader.TiffPageInfo> infos = TiffReader.readPageInfosFromFile(tmp);
            assertEquals(3, infos.size());
            assertEquals(1000, infos.get(0).widthPx);
            assertEquals(150f, infos.get(0).dpiX, 0.1f);
            assertEquals(2480, infos.get(1).widthPx);
            assertEquals(3508, infos.get(1).heightPx);
            assertEquals(3508, infos.get(2).widthPx);
            assertEquals(2480, infos.get(2).heightPx);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }
}
