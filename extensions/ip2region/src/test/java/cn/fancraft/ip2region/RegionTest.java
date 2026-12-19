package cn.fancraft.ip2region;

import java.io.IOException;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RegionTest {
    @Test void mapsBothXdbLayoutsAndUnknownFields() {
        assertEquals(IP2Region.Region.parse("中国|0|福建省|福州市|中国电信",2),
                IP2Region.Region.parse("中国|福建省|福州市|中国电信|CN",3));
        var empty=IP2Region.Region.parse("0|0|0|0|0",3);
        assertNull(empty.country());
        assertNull(empty.city());
        assertThrows(IllegalArgumentException.class,()->IP2Region.Region.parse("invalid",3));
    }
    @Test void rejectsShortAndWrongFamilyFiles(@TempDir Path dir) throws Exception {
        Path file=dir.resolve("bad.xdb");
        Files.write(file,new byte[8]);
        assertThrows(IOException.class,()->IP2Region.validate(file));
        byte[] data=new byte[32];
        data[0]=3;
        data[16]=6;
        Files.write(file,data);
        assertThrows(IOException.class,()->IP2Region.validate(file));
    }
}
