package slash.navigation.maps.tileserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.lang.reflect.InvocationTargetException;
import java.util.List;

import static javax.swing.SwingUtilities.invokeAndWait;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static slash.navigation.maps.tileserver.TileServerMapManager.resolveCopyrightText;
import static slash.navigation.maps.tileserver.TileServerMapManager.retrieveCopyrightText;

public class TileServerMapManagerTest {
    private static final String OVERLAY_NS = "http://api.routeconverter.com/v1/schemas/overlayserver-catalog";
    private static final String MAP_NS = "http://api.routeconverter.com/v1/schemas/mapserver-catalog";

    @TempDir
    public File tmp;

    private static String entry(String element, String id, String activeAttribute) {
        return entry(element, id, activeAttribute, null);
    }

    private static String entry(String element, String id, String activeAttribute, String attribution) {
        return "    <" + element + " id=\"" + id + "\" name=\"" + id + "\" minZoom=\"1\" maxZoom=\"18\"" + activeAttribute + ">\n" +
                "        <host>" + id + ".example</host>\n" +
                "        <urlPattern>/tiles/{z}/{x}/{y}.png</urlPattern>\n" +
                "        <copyright>copyright</copyright>\n" +
                (attribution != null ? "        <attribution>" + attribution + "</attribution>\n" : "") +
                "    </" + element + ">\n";
    }

    private void writeCatalog(String name, String namespace, String... entries) throws IOException {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<catalog xmlns=\"" + namespace + "\">\n" +
                String.join("", entries) + "</catalog>\n";
        File file = newFile(tmp, name);
        Files.writeString(file.toPath(), xml, StandardCharsets.UTF_8);
    }

    private TileServerMapManager scan() throws InvocationTargetException, InterruptedException {
        TileServerMapManager manager = new TileServerMapManager(tmp);
        manager.scanTileServers();
        // scanTileServers() fills the models on the event dispatch thread; wait for it
        invokeAndWait(() -> {
        });
        return manager;
    }

    private static List<String> ids(TileServerMapManager manager) {
        return manager.getAvailableOverlaysModel().getItems().stream().map(TileServer::id).toList();
    }

    @Test
    public void testInactiveOverlayIsNotAvailable() throws Exception {
        writeCatalog("overlayservers.xml", OVERLAY_NS,
                entry("overlayServer", "alive", " active=\"true\""),
                entry("overlayServer", "dead", " active=\"false\""));

        TileServerMapManager manager = scan();
        try {
            assertEquals(List.of("alive"), ids(manager));
            assertTrue(manager.getAvailableOverlaysModel().getItem(0).active());
        } finally {
            manager.dispose();
        }
    }

    @Test
    public void testOverlaysAreSortedAlphabetically() throws Exception {
        writeCatalog("overlayservers.xml", OVERLAY_NS,
                entry("overlayServer", "OpenSeaMap", ""),
                entry("overlayServer", "OpenFlightMap", ""),
                entry("overlayServer", "basemap.at Overlay", ""));

        TileServerMapManager manager = scan();
        try {
            assertEquals(List.of("basemap.at Overlay", "OpenFlightMap", "OpenSeaMap"), ids(manager));
        } finally {
            manager.dispose();
        }
    }

    @Test
    public void testOverlayWithoutActiveAttributeIsAvailable() throws Exception {
        writeCatalog("overlayservers.xml", OVERLAY_NS, entry("overlayServer", "unflagged", ""));

        TileServerMapManager manager = scan();
        try {
            assertEquals(List.of("unflagged"), ids(manager));
        } finally {
            manager.dispose();
        }
    }

    @Test
    public void testInactiveMapIsStillAvailable() throws Exception {
        writeCatalog("mapservers.xml", MAP_NS,
                entry("mapServer", "alive", " active=\"true\""),
                entry("mapServer", "dead", " active=\"false\""));

        TileServerMapManager manager = scan();
        try {
            // the tile download table shows inactive maps with its Active column
            assertEquals(2, manager.getAvailableMapsModel().getRowCount());
            assertFalse(manager.getAvailableMapsModel().getItems().stream()
                    .filter(m -> m.id().equals("dead")).findFirst().orElseThrow().active());
        } finally {
            manager.dispose();
        }
    }

    private static void rescan(TileServerMapManager manager) throws InvocationTargetException, InterruptedException {
        manager.scanTileServers();
        invokeAndWait(() -> {
        });
    }

    @Test
    public void testRescanReplacesAChangedMapAndAddsANewOne() throws Exception {
        writeCatalog("mapservers.xml", MAP_NS, entry("mapServer", "changed", ""), entry("mapServer", "same", ""));
        TileServerMapManager manager = scan();
        try {
            TileServer same = manager.getAvailableMapsModel().getItem(1);
            writeCatalog("mapservers.xml", MAP_NS, entry("mapServer", "changed", "", "new"), entry("mapServer", "same", ""),
                    entry("mapServer", "added", ""));
            rescan(manager);

            assertEquals(List.of("changed", "same", "added"),
                    manager.getAvailableMapsModel().getItems().stream().map(TileServer::id).toList());
            assertEquals("new", manager.getAvailableMapsModel().getItem(0).copyrightText());
            assertSame(same, manager.getAvailableMapsModel().getItem(1));
        } finally {
            manager.dispose();
        }
    }

    @Test
    public void testRescanWhileTheModelsAreFilled() throws Exception {
        writeCatalog("mapservers.xml", MAP_NS, entry("mapServer", "a", ""), entry("mapServer", "b", ""), entry("mapServer", "c", ""));
        TileServerMapManager manager = new TileServerMapManager(tmp);
        try {
            boolean[] rescanned = {false};
            manager.getAvailableMapsModel().addTableModelListener(e -> {
                if (!rescanned[0]) {
                    rescanned[0] = true;
                    manager.scanTileServers();
                }
            });
            // runs the fill on this thread's behalf and passes on what it throws
            invokeAndWait(manager::scanTileServers);
            rescan(manager);
            assertTrue(rescanned[0]);
            assertEquals(List.of("a", "b", "c"), manager.getAvailableMapsModel().getItems().stream().map(TileServer::id).sorted().toList());
        } finally {
            manager.dispose();
        }
    }

    @Test
    public void testRescanDoesNotListAChangedOverlayTwice() throws Exception {
        writeCatalog("overlayservers.xml", OVERLAY_NS, entry("overlayServer", "changed", ""));
        TileServerMapManager manager = scan();
        try {
            writeCatalog("overlayservers.xml", OVERLAY_NS, entry("overlayServer", "changed", "", "new"),
                    entry("overlayServer", "added", ""));
            rescan(manager);
            assertEquals(List.of("added", "changed"), ids(manager));
        } finally {
            manager.dispose();
        }
    }

    @Test
    public void testResolveCopyrightText() {
        assertEquals("Map data &copy; <a href=\"https://example.org/\">Example</a>",
                resolveCopyrightText("OpenStreetMap", "Map data &copy; <a href=\"https://example.org/\">Example</a>"));

        assertEquals("X", resolveCopyrightText("OpenStreetMap", "  X  "));

        String resolved = resolveCopyrightText("OpenStreetMap", "Data:\r\n  <a href=\"https://example.org/\">Example</a>");
        assertEquals("Data: <a href=\"https://example.org/\">Example</a>", resolved);

        assertEquals(retrieveCopyrightText("OpenStreetMap"), resolveCopyrightText("OpenStreetMap", null));
        assertEquals(retrieveCopyrightText("OpenStreetMap"), resolveCopyrightText("OpenStreetMap", ""));
        assertEquals(retrieveCopyrightText("OpenStreetMap"), resolveCopyrightText("OpenStreetMap", "   "));

        assertEquals("Attribution for unknown provider", resolveCopyrightText("NoSuchProvider", "Attribution for unknown provider"));
        assertEquals(retrieveCopyrightText("NoSuchProvider"), resolveCopyrightText("NoSuchProvider", null));
    }

    @Test
    public void testCatalogRoundTripWithAttribution() throws Exception {
        String attribution = "Map data &amp;copy; &lt;a href=\"https://example.org/\" target=\"_blank\"&gt;Example&lt;/a&gt;";
        writeCatalog("mapservers.xml", MAP_NS,
                entry("mapServer", "withAttribution", "", attribution),
                entry("mapServer", "withoutAttribution", ""));
        writeCatalog("overlayservers.xml", OVERLAY_NS,
                entry("overlayServer", "withAttribution", "", attribution),
                entry("overlayServer", "withoutAttribution", ""));

        TileServerMapManager manager = scan();
        try {
            TileServer mapWithAttribution = manager.getAvailableMapsModel().getItems().stream()
                    .filter(m -> m.id().equals("withAttribution")).findFirst().orElseThrow();
            assertEquals("Map data &copy; <a href=\"https://example.org/\" target=\"_blank\">Example</a>", mapWithAttribution.copyrightText());
            assertEquals("copyright", mapWithAttribution.copyright());

            TileServer mapWithoutAttribution = manager.getAvailableMapsModel().getItems().stream()
                    .filter(m -> m.id().equals("withoutAttribution")).findFirst().orElseThrow();
            assertEquals(retrieveCopyrightText("copyright"), mapWithoutAttribution.copyrightText());

            TileServer overlayWithAttribution = manager.getAvailableOverlaysModel().getItems().stream()
                    .filter(o -> o.id().equals("withAttribution")).findFirst().orElseThrow();
            assertEquals("Map data &copy; <a href=\"https://example.org/\" target=\"_blank\">Example</a>", overlayWithAttribution.copyrightText());
            assertEquals("copyright", overlayWithAttribution.copyright());

            TileServer overlayWithoutAttribution = manager.getAvailableOverlaysModel().getItems().stream()
                    .filter(o -> o.id().equals("withoutAttribution")).findFirst().orElseThrow();
            assertEquals(retrieveCopyrightText("copyright"), overlayWithoutAttribution.copyrightText());
        } finally {
            manager.dispose();
        }
    }

    private static File newFile(File parent, String child) throws IOException {
        File result = new File(parent, child);
        result.createNewFile();
        return result;
    }

    @Test
    public void testVectorMapIsNoAvailableMap() throws Exception {
        writeCatalog("mapservers.xml", MAP_NS,
                entry("mapServer", "raster", ""),
                entry("mapServer", "vector", " vector=\"true\""));

        TileServerMapManager manager = scan();
        try {
            assertEquals(List.of("raster"), manager.getAvailableMapsModel().getItems().stream().map(TileServer::id).toList());
            assertEquals(List.of("vector"), manager.getAvailableVectorMapsModel().getItems().stream().map(TileServer::id).toList());
        } finally {
            manager.dispose();
        }
    }
}
