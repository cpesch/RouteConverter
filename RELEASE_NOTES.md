# Release notes

## Next release

### New features

- Cadence is now read and written for Garmin FIT, GPX 1.1, TCX, CSV and Excel files, so it is no longer lost when converting, for example, FIT to GPX; it can be shown as a column in the position list and in the profile
- Several offline maps can be displayed together as one map, for example neighbouring countries: select them in the Maps dialog and click Display; offline search and points of interest use all of them. After a map download a message offers to show the new maps with the current one
- A check mark in the Maps dialog shows which maps are displayed
- SeeYou waypoint files (*.cup), used by SeeYou, XCSoar and other gliding software, can be opened and saved; tasks in them are not read
- Route files of CoPilot 10 (*.trp) can be opened; saving them is not supported yet
- Flight plans of X-Plane (*.fms) and Little Navmap (*.lnmpln) can be opened and saved; departure, arrival and approach procedures, runways and airways are not kept
- New online maps: ViaMichelin and OpenFreeMap Liberty, Bright and Positron, drawn as vector maps
- GPS TrackMaker files (*.gtm), also compressed ones (*.gtz, *.gtm.gz), can be opened; they are saved as *.gtm. Waypoints, routes and tracks are kept, icons, colours and images are not
- Tab delimited text files of Garmin MapSource and BaseCamp (*.txt) can be opened and saved, with waypoints, routes and tracks; positions may be latitude and longitude, British National Grid, Swiss grid or UTM

### Changes

- The address, name, zoom levels and attribution of the ViaMichelin map come from the same catalog as those of the other online maps, so the map keeps working without an update of RouteConverter when Michelin changes its address
- View → Show Map Overlays lists the overlays alphabetically
- The Maps dialog keeps the selected offline maps after a map download
- Selecting a small map in the Maps dialog, for example Berlin, no longer zooms in so far that nothing around its border helps to locate it
- Options → API Keys has a link to a help page that explains which keys there are, what they cost and how to get one; "Get key" for Google opens the RouteConverter help page about Google API keys (#540)
- If the online map shown at startup needs an API key and none is entered, a message says so; click it to enter the key (#540)
- Thunderforest and Mapbox keys are only used for maps whose catalog entry names the key provider, as for all other providers. If you added one of their maps in your own map servers file, put the key into its URL or add an `apiKey` element
- Downloads and requests to web services now use Apache HttpClient 5.7, up from 5.6.6
- The log file is usually less than half as long: one line per message with a sortable time, the same in every language, and one line per download. That makes error reports smaller, too
- The log file shows how many tiles were requested and downloaded from each online map and overlay, for the session and in total
- The log file shows how often each web service such as GeoNames or Google was used, also if there is no API key for it

### Fixes

- The message that the online map used last is no longer available was often skipped or gone at once; it now shows reliably and for 10 seconds (#540)
- Map files stayed open after the maps directory was scanned again, for example after each map download; unchanged maps are now kept and the others are closed
- Deleting an offline map switched to OpenStreetMap even if another online map was displayed
- Downloads failed with a ChecksumError although the file was complete, if the provider had published a newer version than RouteConverter's catalog knew, for example the monthly OpenAndroMaps maps
- Downloads from the Maps and Themes dialogs were checked against the catalog of the last session until the next start, so a new version of a map failed with a ChecksumError although the updated catalog knew it
- CSV files saved by Excel as "CSV UTF-8" lost their first column, often the latitude; it is now read
- CSV and Excel files: a column named "long" is read as longitude
- The credits of a map were cut off on the right; they are now shown in full below the map
- Some Garmin FIT recordings, for example from a fēnix watch, showed no track on the map
- Garmin FIT courses with course points: the course line and the course points are now read as two position lists instead of one mixed list, and course points keep their names without an appended number
- Only the first part of a Garmin FIT file made of several chained FIT files was read
- If a file was opened while RouteConverter was still starting, the map sometimes stayed zoomed out instead of showing the whole route
- A new version of the list of online maps took effect only with the next start; new maps and changed entries now show at once
- Options → API Keys: Test reported any key for Top-O-Map as working, even a wrong one
- A click on the credits of a map always opened the last link; it now opens the link under the mouse, also in the credits of map overlays

## 3.9 — 2026-12-27

**GitHub Release:** https://github.com/cpesch/RouteConverter/releases/tag/3.9

### Highlights (EN)

RouteConverter 3.9 handles all of its file formats itself and no longer needs GPSBabel. It opens more of what Google exports: Google Takeout archives and location histories, saved and shared lists of places, and Google Maps directions links with all their stops. Position list > Manage… reorders, renames and deletes the routes and tracks of a file in one place. Online maps that offer high-resolution tiles are sharp on HiDPI and Retina displays, and Options > API Keys lists every map provider that needs a key, with a link to get one and a Test button. The portable version for Windows now brings its own Java.

Most important fixes:

- Switching the map over a slow connection no longer freezes RouteConverter
- ZIP archives such as Google Takeout exports: files larger than 8 KB inside them are read, too
- When saving fails, the existing file keeps its content
- GraphHopper no longer asks again for routing data you have already downloaded

### Was ist neu (DE)

RouteConverter 3.9 verarbeitet alle seine Dateiformate selbst und braucht GPSBabel nicht mehr. Es öffnet mehr von dem, was Google exportiert: Google-Takeout-Archive und Standortverläufe, gespeicherte und geteilte Ortslisten sowie Google-Maps-Routenlinks mit allen Zwischenzielen. Unter Positionsliste > Verwalten… lassen sich die Routen und Tracks einer Datei an einer Stelle sortieren, umbenennen und löschen. Online-Karten mit hochauflösenden Kacheln sind auf HiDPI- und Retina-Bildschirmen scharf, und Optionen > API-Schlüssel zeigt alle Kartenanbieter, die einen Schlüssel brauchen, mit einem Link zum Schlüssel und einem Test. Die portable Version für Windows bringt jetzt ihr eigenes Java mit.

Die wichtigsten Fehlerbehebungen:

- RouteConverter friert beim Kartenwechsel über eine langsame Verbindung nicht mehr ein
- ZIP-Archive wie Google-Takeout-Exporte: Auch enthaltene Dateien über 8 KB werden gelesen
- Schlägt das Speichern fehl, behält die vorhandene Datei ihren Inhalt
- GraphHopper fragt nicht mehr erneut nach Routingdaten, die schon heruntergeladen sind

### New features

- Online maps and overlays that need a key are marked 'needs key'; choosing one opens Options → API Keys with that provider's field. Maps that work without a key but show a watermark, such as Thunderforest's, are marked 'watermark' and still switch. The Maps dialog shows the same marks (#500)
- Garmin POI (.gpi) files: the position list now takes the name of the POI collection stored in the file, for example BMW_Motorrad_v18, and saving a position list as .gpi stores its name there
- Google Maps saved lists (Favorites, Want to go, own lists) exported by Google Takeout as CSV can now be opened, also from German Takeout exports, as can the nearby places you follow (with their address, which helps when adding coordinates); they carry no coordinates, so add them with Position > Complete… > Coordinates (places whose link has coordinates get them right away)
- The offline map themes Biker, Dark, Indigo and Motorider that come with the map renderer can now be chosen next to Default and Osmarender
- Google Maps commute routes exported by Google Takeout (Commute routes.json, Routen für Pendelstrecke.json) can now be opened: their start and destination places become a waypoint list
- Offline MBTiles maps whose tiles are stored as WebP images can now be displayed; before, only PNG and JPEG MBTiles opened
- Position list > Manage… reorders, creates, renames, deletes and changes the type of the position lists of a file, for example the routes and tracks of a GPX file; it replaces the New, Rename and Delete buttons below the position list; the position list, its type and the Manage button now share one row, the map toggle moved to the Format row, and the Content line moved into the tool tip of the position list (#400)
- Tour Exchange Format (.tef) files can now be written. No program is known to import them; for Map&Guide use the BCR format (#386)
- MTK logger binary files (.bin) from iBlue 747, Qstarz BT-Q1000, Transystem and other MediaTek-based GPS loggers can be read
- Online maps and overlays show the attribution supplied by the map catalog, so new map providers can name their exact terms without a RouteConverter update; applied overlays now show their attribution next to the map's (#438)
- Pasting or opening a Google Maps directions link now imports the coordinates of every stop, any via-points dragged onto the route, and names the route after the travel mode shown in Google Maps, for example "Hamburg to Hannover (bicycle)" (#439)
- GSI Japan, the high-resolution elevation data of the Geospatial Information Authority of Japan, is now available as an elevation service; it is picked automatically for positions in Japan and falls back to the previous services elsewhere (#544)
- The login dialog has a "Forgot password?" link that lets you set a new password by email.
- Obfuscated Garmin POI (.gpi) files, as commercial POI packages often come, can now be read; GPSBabel could not read them (#453)
- Garmin POI (.gpi) files in other code pages than Western European, for example Central European, Cyrillic, Greek or UTF-8, can now be read; GPSBabel refused them (#453)
- Pasting or opening a Google Maps shared list link (maps.app.goo.gl or the full placelists/list link) now imports it as a waypoint list, one waypoint per place, named after the list (#445)
- Garmin POI (.gpi) files: the address, phone number, e-mail and web address of a POI are now read into its description; before, they were lost on the way through GPSBabel
- Garmin POI (.gpi) files are read more leniently: Thai, Japanese, Chinese, Korean, Vietnamese and ASCII code pages and an unknown code page no longer decline the file, a string with the preferred language of the user is chosen from multi-language texts, texts of 32 KB and more, empty texts and description records with a plain text or a web address are read, and a broken POI or a file that ends early costs only that POI, not the whole file
- KML and KMZ files with areas (polygons), for example drawn in Google My Maps or Google Earth, can now be opened: the outline of each area becomes a track
- Online maps that offer high-resolution tiles now look sharp on HiDPI and Retina displays
- Options → API Keys lists every map provider that needs a key, with a link to get a key and a Test button that shows a green check mark for a working key and a red cross with the reason for a rejected one; it also tests the Google key and the GeoNames user
- View → Themes… has a Delete button that removes downloaded map themes together with their graphics; graphics that another theme still uses are kept

### Changes

- Routing with Google now uses Google's Routes API, since new Google projects can no longer enable the Directions API. The route now follows the road instead of cutting corners. If you already use Google for routing, enable the Routes API for your API key in the Google Cloud Console once; Options → API Keys → Test now checks that, too
- Snapping positions to roads now works with Google routing by car, too. Enable the Roads API for your Google API key to use it
- Find place can search Google for shops, restaurants, sights and other places by name or kind, preferring those near the visible map, and lists them with name, address and category. Enter your own Google API key, enable the Places API (New) for it and tick "Use Google Places for places and names" below the geocoding service in the options. It is off by default, since Google charges for searches beyond the free monthly requests
- Find place can search along the route with "Google Places", for example for petrol stations: it lists up to 20 places in the order in which you pass them, and Insert puts them between the right positions
- Position > Complete… > Coordinates finds the exact place for Google Maps links and saved lists from Google Takeout that carry no coordinates, instead of the first hit for its name, if you have entered a Google API key and enabled the Places API (New) for it. Do this before you save the list in another format, since that drops the reference to the place
- Position > Complete… > Postal Address also writes the name of the place, such as a shop or restaurant within 20 m, in front of the address if you have ticked "Use Google Places for places and names" in the options. Positions that are at most 10 m apart share one request, which helps with tracks, and RouteConverter asks before it sends more than 100 requests, since Google charges for those beyond the free monthly ones
- Options → API Keys → Test also checks whether a Google API key may use the Places API (New)
- Map keys are now looked up per map provider from the map catalog. RouteConverter no longer ships built-in Thunderforest or Mapbox keys: enter your own free key in Options → API Keys. A Thunderforest or Mapbox row of your own map catalog that already has the key in its URL keeps using that one
- Only Internet Shortcuts (.url files with an [InternetShortcut] section) are followed to the web address they point to, and only http and https ones; links in emails, README files and other texts are no longer followed, so reading or probing a file does not load web pages any more. The exception are short links of Google Maps (maps.app.goo.gl) and Kurviger (kurv.gr): one found in a file is still resolved with a request to that service. Followed addresses, as in KML network links, time out after 10 s to connect and 30 s without data, and are not read beyond 64 MB
- After reading a ZIP archive, the log lists the files and formats that took longest to read, to find out what makes large archives such as Google Takeout exports slow
- Reading a large ZIP archive such as a Google Takeout export is faster: the CSV formats give up after the header line when it names no position columns, instead of parsing every row of every health-data CSV
- Reading a large ZIP archive such as a Google Takeout export is faster: inside ZIP archives and when converting from the command line, files with an extension that names their content (.csv, .json, .gpx, .kml, .kmz, .tcx, .fit and photos as .jpg, .jpeg, .png, .heic) are only read as that kind of file and no longer tried as every other format; a misnamed file, for example a GPX file named .csv, may now be read as an empty list or not recognized there. Opening a file in the program, drag and drop and recent files still try all formats
- Position lists read from a file inside a ZIP archive are named after that file when it has no name of its own, for example gps_location_2024-01-09 in a Google Takeout export
- RouteConverter now runs on Java 25: the Windows, macOS and Debian downloads bundle it, now also the portable version for Windows, which needed an installed Java before; the Linux jar needs Java 25 or later installed and says so on an older Java (#167)
- The command line version (RouteConverterCmdLine.jar) says that it needs Java 25 when it is started with an older Java, instead of failing with an UnsupportedClassVersionError
- Geocaching.com/EasyGPS (.loc) files are read and written by RouteConverter itself and no longer need GPSBabel (#384)
- Garmin POI Database (.xcsv) files are read and written by RouteConverter itself and no longer need GPSBabel (#385)
- Tour Exchange Format (.tef) files are read by RouteConverter itself and no longer need GPSBabel (#386)
- TomTom POI (.ov2) files are read and written by RouteConverter itself and no longer need GPSBabel (#387)
- iGO8 Track (.trk) files are read and written by RouteConverter itself and no longer need GPSBabel (#388)
- Garmin PCX5 (.wpt) files are read and written by RouteConverter itself and no longer need GPSBabel (#389)
- CompeGPS Data route, track and waypoint files (.rte, .trk, .wpt) are read and written by RouteConverter itself and no longer need GPSBabel (#390)
- OziExplorer route, track and waypoint files (.rte, .plt, .wpt) are read and written by RouteConverter itself and no longer need GPSBabel (#391)
- FAI/IGC Flight Recorder (.igc) files are read and written by RouteConverter itself and no longer need GPSBabel (#392)
- Alan Map 500 Tracklog (.trl) and Waypoints and Routes (.wpr) files are read and written by RouteConverter itself and no longer need GPSBabel (#432)
- Holux M-241 Binary (.bin) files are read by RouteConverter itself and no longer need GPSBabel (#433)
- Magellan MapSend (.wpt) files are read and written by RouteConverter itself and no longer need GPSBabel (#431)
- National Geographic TOPO! 3 and 4 (.tpo) files are read by RouteConverter itself and no longer need GPSBabel; the format is now listed as National Geographic Topo 3/4 (#450)
- Garmin MapSource 6.x (.gdb) files are read and written by RouteConverter itself and no longer need GPSBabel (#451)
- Garmin MapSource 5.x (.mps) files are read and written by RouteConverter itself and no longer need GPSBabel (#452)
- Garmin POI (.gpi) files are read and written by RouteConverter itself and no longer need GPSBabel (#453)
- GPSBabel is no longer needed: RouteConverter reads and writes all of its formats itself, no longer downloads GPSBabel on Windows and macOS, and the GPSBabel path is gone from Extras > Options
- Every menu entry and submenu now has an icon (#400)
- Maps and overlays from the OpenStreetMap tile servers keep their tiles on disk across restarts, in the cache folder of the application directory, and download a tile again only once it is older than 7 days, as the OpenStreetMap tile usage policy asks; before, every start downloaded all tiles again; each map keeps up to 4096 tiles, fewer on a high-resolution display, whose tiles are larger
- Opening an offline map for the first time selects a theme made for that map's provider, for example Elevate for OpenAndroMaps and the Freizeitkarte theme for Freizeitkarte maps, if it is downloaded; a theme you chose for a map or provider is kept
- Position > Complete… > Coordinates also tries the name alone when a description like "name; note" finds nothing, and requests to the public Nominatim and Photon servers are spaced one second apart, as their usage policies ask
- A Google Takeout Records.json export of several hundred MB to a few GB now opens without running out of memory (unpack it from the Takeout ZIP archive first, since files larger than 64 MB inside a ZIP archive are skipped), skips inaccurate Wi-Fi/cell fixes, keeps speed and heading, and splits into one track per day and phone instead of merging several phones into one zig-zag track; a Semantic Location History export now gets one named track per trip, for example "2021-01-05 10:12 CYCLING", instead of merging a whole day into one track, and a visit without a name now falls back to its address (#441)
- The log names every location search with the service used, the number of results and how long it took, and which service failed
- BRouter is updated to 1.7.11: calculated routes no longer have gaps bridged by a straight line where a road crosses the border between two cells of the routing data
- View > POIs… and Position list > Manage… have a ? button that opens their help page; the POIs dialog now has 'Show on map' and the status text below the categories

### Fixes

- The Linux jar started on macOS shows RouteConverter in the menu bar while it starts, no longer JavaVersionGuard
- CSV files with the column names lat, lon or lng are read correctly: with the header lat,lon,name, latitude and longitude were swapped before. A name column is used as the description if there is no description column. Excel files accept lat, lon and lng, too
- Inserting positions from the route planning or at a fixed distance, and Position > Complete… > Time, now calculate times between the nearest positions that have a time. Before, only the first and last time of the selection counted, so the track jumped back and forth in time at the positions in between. Complete… > Time no longer replaces times that are already there; delete them first to have them calculated again
- GraphHopper no longer asks at every new position to download routing data that was downloaded since RouteConverter was started, for example britain-and-ireland; before, only a restart helped
- Downloading a map with its routing and POI data now fetches the files of that region only; before, GraphHopper often got a neighbour or a whole continent, for example Greenland for Iceland and Norway for the Faroe Islands, and POI data came for all neighbours and twice. Maps from Openandromaps get the POI data of Openandromaps, and with several maps selected every one gets its routing data
- The POI coverage shown on the map now includes POI data downloaded from Openandromaps, and the routing coverage shows the area of the graph that is present, not that of a missing one
- The map and theme lists next to the map open wide enough for the longest name; on macOS long names were cut off
- On HiDPI and Retina displays the map could stop drawing until the next start, because the tiles kept in memory used it up; their number now depends on their size and the available memory
- Switching the map or removing an overlay while online map tiles were still loading over a slow connection could freeze RouteConverter for good
- The zoom level box above the map showed three dots instead of the zoom level with the System look and feel on Windows
- Selecting a map in the Maps dialog right after the start, before the routing data catalog has loaded, no longer crashes RouteConverter
- The question whether to send anonymous error reports, asked once at start, no longer hides behind the main window, where it could not be answered while RouteConverter waited for it, most often when the window opens maximized
- Garmin MapSource 5.x (.mps) files: saving a waypoint list, a route or a track writes only that list, no longer a route and a track besides
- Garmin MapSource 6.x (.gdb) files: saving a waypoint list, a route or a track writes only that list, no longer a route and a track besides; points that exist only in a route are written as hidden route points, as MapSource does, so saving a file again no longer adds waypoints and BaseCamp no longer lists the route points as waypoints. Reading such a file, the turn points of a calculated route no longer show up as waypoints
- CompeGPS and TwoNav (.trk, .rte, .wpt) files are now written the way TwoNav writes them, as UTF-8: TwoNav shows the euro sign and every other character, and no longer drops the last point of a route; years after 2069 and milliseconds are kept
- OziExplorer track, route and waypoint files saved as UTF-8 by other programs, with or without a byte order mark, are now read with their umlauts and other non-Latin characters; before, a byte order mark made the file unreadable and UTF-8 text came out garbled
- Garmin POI (.gpi) files: positions with seven decimals are written and read back unchanged, where saving and reopening could move them by up to 9 mm; a text longer than 65 535 bytes is cut instead of written as a broken text
- Names that end in an English number word, such as Camp Seven, stay as they are when saved as Garmin POI (.gpi) or Garmin MapSource 6.x (.gdb) file, instead of becoming Camp 7; in Magellan MapSend files they do if the name fits its 8 characters
- Garmin POI (.gpi) files: saving a position list of 60,000 points now takes about half a second instead of 37 seconds
- FAI/IGC Flight Recorder (.igc) files: damaged lines, a byte order mark, a missing A record and a damaged task declaration no longer make the whole flight unreadable; a small step back in the fix times no longer moves the rest of the flight to the next day; no-fix positions at 0/0 and fixes with impossible coordinates are skipped; a task without turn points and a second task are read; pilot names, tasks and turn points saved as UTF-8 are read with their umlauts, where an Å could make the whole task disappear
- FAI/IGC Flight Recorder (.igc) files are written with all header records the FAI specification requires and the date as HFDTEDATE, fixes are rounded to whole seconds and meters, and altitudes outside -9999 to 99999 m no longer corrupt the fix record
- Holux M-241 and MTK logger binary (.bin) files: a damaged or missing byte costs one position instead of the rest of the 64 KB block, positions with impossible coordinates are skipped, a format change at a block start without a separate marker and an erased first header are read, a log that wrapped around in overwrite mode is read from its oldest position on, logs of the iBlue 747 and other loggers set to log only positions with a fix open again, and a log that cannot be read opens with an error that says what is wrong instead of as an empty position list
- Garmin MapSource 6.x (.gdb) files: a damaged record no longer makes the whole file unreadable, the other records are read. Waypoints of older MapSource 6 files keep their time when they have a street address or a leg time, routes with avoided areas or roads keep their notes, and umlauts and the euro sign of older files are read correctly. Saving a route with two points of the same name now writes a file that can be read back; positions are rounded to the nearest unit instead of cut off, so +180° stays +180°, and no longer depend on the display precision; large files are read and written much faster. Routes with several points of the same name that RouteConverter 3.8 or GPSBabel saved open with every point at its place. Garmin MapSource 5.x (.mps) files are saved with the same rounding
- A damaged or truncated National Geographic TOPO! (.tpo), Magellan MapSend (.wpt), iGO8 (.trk), Garmin MapSource 6.x (.gdb), Garmin POI (.gpi) or FAI/IGC Flight Recorder (.igc) file of which nothing can be read now opens with an error that says what is wrong, instead of as an empty position list; .gdb files of BaseCamp and HomePort name their file format version, which RouteConverter cannot read yet
- Garmin MapSource 5.x (.mps) files: saving waypoints or route points with the same name at different places keeps all of them, named Name.1, Name.2 and so on, instead of dropping them or moving route points onto another waypoint; track times before 1970 or after 2038 are saved without time instead of as 2106; routes and tracks without name get the same name on every save. Reading no longer gives track points without time the time of the previous point, files of MapSource 3.6 and 4.0 and waypoints with a street address are read, and a file that ends early or has a damaged record keeps the records before it; a damaged file with nothing left to read opens with an error instead of as an empty position list
- Random data, Magellan MapSend tracks and other binary files are no longer read as dozens of garbage tracks of a Wintec WBT-202 (.tes) file, and OziExplorer Event and Point files are no longer read as waypoints with mixed-up coordinates
- TOPO! files whose compass style "Red Without Arrow" was renamed, MapSend files with other version signatures and iGO8 tracks with points far apart are now read
- Garmin PCX5 (.wpt) files: descriptions of positions less than 10° from the equator no longer lose their first letter when saved and opened again; text in the elevation column, unknown track elevations and the Garmin "no date" 31-DEC-89 are read as unknown instead of 0 m, -99999999 m or 1989; lines of unknown record types and single damaged lines no longer make the whole file unreadable, positions with impossible coordinates are skipped, and dates with four digit years and times without seconds are read; positions whose names share their first six characters get unique names when saved, as Waypoi, Wayp.1, Wayp.2; a coordinate just below a full degree is saved as that degree instead of with 60 minutes; a format line whose latitude, longitude or comment column is found by name no longer misses that column on a computer set to Turkish
- Tour Exchange Format (.tef) files: positions without elevation are saved without one instead of at 0 m; files whose item count is wrong or missing, with empty or comma decimal altitudes, with blank lines before the XML declaration or in Windows-1252 without encoding declaration are read; items without coordinates are skipped instead of placed at 0°/0°; a damaged file keeps the items before the damage, and a file without any readable item opens with an error
- iGO8 Track (.trk) files: the name of the position list is saved as the title of the track and read back as its name; a cut off file or one with a wrong size field keeps its complete points, as with GPSBabel; positions without time continue from the time before instead of jumping back to 1970, and times before 1970 or after 2106 no longer wrap around
- Magellan MapSend track files are read again as a track, as they were with GPSBabel, instead of as garbage tracks of another format; track points with impossible coordinates are skipped and impossible times are left empty
- Alan Map 500 files: waypoints with impossible coordinates are skipped instead of placed far off the map, impossible dates are read as no time instead of the year -1 or 30000, an unknown track elevation stays unknown instead of reading as -0.2 m, elevations above 6553 m and speeds above 163 km/h are saved as unknown instead of as wrong values, and saving a track of more than 2500 points splits it instead of failing
- A damaged National Geographic TOPO! (.tpo) file now opens with everything that is still readable, instead of not at all; a huge track is skipped instead of running out of memory, and symbols are named after their symbol style, for example Yellow Diamond, instead of SYM 1
- A Navigon Mobile Navigator link in a file saved as Unicode (UTF-16) text, as Outlook and Word save it, is now read; before, the file came out as garbage tracks
- ZIP archives written as a stream, such as Google Takeout exports, now open completely: files larger than 8 KB inside them were skipped; a damaged file inside a ZIP archive no longer ends reading the others, a partly downloaded archive is read up to where it breaks off, and files larger than 64 MB inside are skipped; if nothing else in the archive can be read, the error names the skipped file. Archives whose file names have umlauts in a DOS code page, as Windows Explorer writes them, open as well, and an archive with thousands of archives inside each other or with gigabytes of empty data no longer crashes or blocks RouteConverter
- Photos in a Google Takeout ZIP archive are now placed from the JSON file Google writes next to each photo (IMG_1.jpg.json), since Google removes the GPS data from most photos; photos without any location no longer show up as position lists without coordinates
- Clicking on the map no longer fails with an error while a position marker has no place on the screen yet
- Windows: offline maps, themes and elevation data on the disk that are missing in the list of downloads are added to it at startup and checked for updates, as on macOS and Linux
- Exporting a single position list no longer marks the opened file as saved: closing RouteConverter or opening another file asks again whether to save the changes
- Saving position lists opened from a ZIP archive asks before it overwrites a file of the same name next to the archive, and goes on with that file afterwards
- When files inside a ZIP archive are skipped because they are too large, RouteConverter says so after opening the rest
- Position lists with the same content can be chosen one by one in the position list selector, which always showed and selected the first of them
- The tiles kept on disk for online maps are limited to 512 MB in total, the oldest are deleted first; tiles for another display scale are deleted once they are older than 7 days
- Downloaded offline maps and themes that are unpacked into a folder, for example from RouteConverter Themes or OpenAndroMaps, no longer show as Outdated after RouteConverter restarts, and restarting such a download no longer ends in a file error
- The Downloads dialog shows the size and date of downloads that are unpacked into a folder, such as themes and elevation data, instead of question marks
- A map or theme that was removed from the server no longer stays in the list of downloadable maps and themes until the next start
- A KML file with network links, one of which cannot be followed, opens with all its own positions and the other links in its own format; before, it was taken for an iGO8 route and the positions after the link were lost. Network links to local files and network shares are no longer followed, only http and https ones
- A ZIP archive with several KML files no longer loses the positions of the first file and shows those of a later file twice
- A ZIP archive whose files all have the same format is now shown and saved in that format, for example KML, instead of always as GPX 1.1; archives with mixed formats, with photos and with several files of a format that stores only one position list, such as CSV or NMEA, still use GPX 1.1
- When a file cannot be saved, for example a flight with a position without a time as .igc, the existing file keeps its content; before, it was left empty
- Undo changes the position list that was edited, also after another list was selected in Position list > Manage… or a list was deleted, and undoing the deletion of a list can be redone
- Position list > Manage… no longer deletes the last position list of a file; at least one has to remain
- Position lists with the same content, for example after opening a file twice, are told apart when selecting, renaming and deleting them in Position list > Manage…
- Answering the question about unsaved changes with Yes and then cancelling Save As, or a failed save, keeps the position lists instead of dropping them
- A ZIP archive whose settings or README files carry no positions, such as a Google Takeout export, is now shown in the format of the files that do, instead of as GPX 1.1; a ZIP archive without any positions is reported as not readable instead of opening as an empty position list in a random format
- An offline MBTiles map that RouteConverter cannot display, such as one with vector tiles, no longer stays locked on Windows until RouteConverter exits
- Google Takeout saved places and reviews without location information no longer show up as positions at 0°/0° in the Atlantic when opened as GeoJSON; they come in as positions without coordinates (#440)
- CSV files whose column names are written in lower case, such as timestamp, latitude, longitude and altitude in the GPS location files of Fitbit and Google Health in Google Takeout, are now read with their coordinates, elevation and time; times like 2024-01-09T09:14:11Z are understood
- Google Takeout reviews (Reviews.json / Bewertungen.json) now show their star rating and review text in the description when opened as GeoJSON (#440)
- OziExplorer route and waypoint files whose lines are padded with commas, as spreadsheet exports write them, and OziExplorer CE Route2 (.rt2) files are read again
- OziExplorer (.plt, .rte, .wpt, .rt2) and CompeGPS Data files with a datum under the name OziExplorer uses, for example Ord Srvy Grt Britn, Tokyo or Pulkovo 1942 (1), are now converted to WGS 84; files with a datum RouteConverter does not know open with WGS 84 coordinates instead of not at all. Positions near the poles and the date line no longer jump far away
- OziExplorer files: garbled, empty and out-of-range lines no longer add positions at 0°/0° or beyond the poles, absurd times and altitudes are dropped, times before 1970 are kept, files with old Mac line endings or an altitude unit other than feet or meters are read, and commas in names and descriptions are kept by writing and reading character 209 (Ñ), as OziExplorer does. Times at a full second come back as that second instead of a few milliseconds early. Tracks are saved with altitudes to a tenth of a foot and without the name ComplimentsOfGPSBabel when they have none
- CompeGPS Data files: waypoint (.wpt) and route (.rte) files are saved with waypoints and route as CompeGPS and TwoNav expect them instead of as a track, so names and descriptions survive; an unknown altitude is saved as -9999 as TwoNav writes it. Reading no longer gives up or invents dates on odd or damaged dates and times, the placeholder dates of CompeGPS, TwoNav and Garmin are read as "no time", a waypoint named A or with blanks in its name is read correctly, blanks written as _ by TwoNav come back as blanks, lines without coordinates are skipped instead of becoming positions at 0°/0°, and files in UTF-8 that do not say so are read
- The Delete positions dialog now shows distance, threshold and speed in the unit system chosen under Extras > Options > Display (Metric / Statute / Nautic), instead of always in meters and km/h (#398)
- Top and Bottom in the positions table keep the moved positions selected (#403)
- Dragging positions to another row of the positions table no longer mixes up the order of the positions in between (#401)
- Switching a map overlay on or off while the map is redrawing no longer stops the map from drawing
- Map overlays keep loading their tiles after the map or theme has been changed, and a downloaded overlay tile shows up at once instead of with the next movement of the map
- Online maps and overlays no longer show up twice in View > Maps > Online when a leftover file sits next to the downloaded map catalog (#395)
- RouteConverter started from the Debian package now shows the startup splash screen, like the Linux jar does (#394)
- The map selector and View > Maps > Online now show the name of each online map instead of its id and list the online maps alphabetically, also those from your own userservers.xml. Once after the update, the displayed online map falls back to OpenStreetMap and the Active ticks in View > Maps > Online return to their defaults (#417)
- Show Map Overlays no longer offers overlays that the map catalog marks as inactive, such as the discontinued OpenStreetMap Hillshading (#426)
- Debian: dates, times and numbers follow the language of the system, and files in Japanese, Chinese, Hebrew, Thai and other character sets show the right characters; the bundled Java lacked the data for both
- Google Timeline (.json) files are read again when the Android export's first segment is a trip memory, when the file starts with a byte-order mark, and Google Takeout "Location History" exports (Records.json and Semantic Location History) are now read as well (#429)
- Updates of the offline maps from alternativaslibres.org and osm.paws.cz are recognized: the nightly map catalog update now finds a map that is not the first file in its zip and reads map headers larger than 16 KB
- Opening a text or web page file with many web links no longer takes minutes: the Google Maps URL and GeoHack URL readers search such files much faster. This also speeds up opening ZIP archives such as Google Takeout exports, where a single README took them seconds
- OziExplorer route (.rte) files now keep the description of each route point, which was lost; waypoint files cut the name and the description separately, so a long name no longer eats the description, and saving no longer shortens the descriptions in the open position list
- Names and descriptions with commas, line breaks, tabs or characters that are not valid in XML no longer break the written OziExplorer, CompeGPS, Garmin PCX5, Garmin POI Database, TomTom POI, Tour Exchange Format and Magellan MapSend files: such a character is replaced by a space, so the file reads back with all its positions
- Magellan MapSend (.wpt) files whose names contain a NUL character are read up to that character
- TomTom POI (.ov2) files: points west of Greenwich or south of the equator are saved at their exact position, where they moved about 1 m towards it; files with UTF-8 names, with a damaged or padded end and with characters that Windows-1252 leaves undefined are read, the last ones written back unchanged; characters that cannot be saved are reported in the log
- Geocaching.com/EasyGPS (.loc) files are read more leniently: files with umlauts but without encoding declaration, UTF-16 files and files with control characters open, a damaged end keeps the waypoints before it, and waypoints with broken or missing coordinates are skipped instead of ending up at 0°/0°
- Garmin POI Database (.xcsv) files are read more leniently: names and descriptions in double quotes keep their commas, lines may end with a carriage return only, and a byte order mark, a header line, comment lines starting with # or ; and Windows-1252 text are understood
- Options and the photo panel no longer fail with an error when the stored time zone is not in the time zone list
- A photo that cannot be read no longer stops the positions table from painting; it shows no thumbnail instead
- An invalid value typed into the positions table no longer opens error dialogs in a loop until RouteConverter crashes
- Updating an offline map theme no longer leaves behind files that the new download dropped or renamed; before, an old file could keep showing up as an extra theme or, on Linux, as a theme that still used its outdated graphics (#483)
- Excel files with text in a column that holds numbers, such as speed or coordinates, no longer crash RouteConverter when they are opened; text that is a number is read as that number
- Names and dates that RouteConverter makes up, such as WPT001, always use the digits 0-9: when saving Garmin MapSource, Garmin PCX5 and Magellan MapSend files, and when opening TomTom POI, Holux and other MTK logger, National Geographic TOPO!, Google Timeline and FIT files; before, a language with its own digits, such as Arabic, turned them into question marks in the saved file
- An elevation or address lookup with a GeoNames user that GeoNames rejects, for example because the web services are not enabled for it, now fails with the reason GeoNames gives; before, only an unknown user was recognized
- iGO8 Route (.kml) files are now recognized as such and show the name of the route; before, they opened as Google Earth files with "iGO-Route/" in front of the name
- Kurviger links open again: RouteConverter now reads links on kurviger.com and short links on kurv.gr with the names of the waypoints and of the route; before, it only read older links on kurviger.de. Kurviger URL files are now written with kurviger.com, which RouteConverter 3.8 and older cannot read
- The Debian/Ubuntu package (`RouteConverterLinux.deb`) installs on Ubuntu 22.04 and Debian 12, too; before, it asked for a package that only Ubuntu 24.04, Debian 13 and newer have

## 3.8 — 2026-11-15

**GitHub Release:** https://github.com/cpesch/RouteConverter/releases/tag/3.8

### Highlights (EN)

RouteConverter 3.8 gets a fresh look on Windows and Linux: a modern light or dark theme that follows your system, with sharp text, icons and maps on high-resolution displays. View > POIs shows every bank, toilet or other category of points of interest on the map, and you can hide the other position lists of a file, such as the thousands of daily tracks of a Google Timeline export.

Most important fixes:

- Excel files keep sorted, reverted and moved positions when saved
- The crashes reported most often from 3.7 are fixed
- Windows: dates and times follow your regional settings again
- macOS: large maps no longer run out of memory

### Was ist neu (DE)

RouteConverter 3.8 bekommt unter Windows und Linux ein neues Gesicht: ein modernes helles oder dunkles Design passend zur Systemeinstellung, dazu scharfe Schrift, Symbole und Karten auf hochauflösenden Bildschirmen. Unter Ansicht > POIs zeigt die Karte alle Banken, Toiletten oder andere POI-Kategorien an, und die übrigen Positionslisten einer Datei lassen sich ausblenden – etwa die tausenden Tagestracks einer Google-Zeitachse.

Die wichtigsten Fehlerbehebungen:

- Excel-Dateien behalten sortierte, umgekehrte und verschobene Positionen beim Speichern
- Die am häufigsten gemeldeten Abstürze von 3.7 sind behoben
- Windows: Datum und Uhrzeit folgen wieder den Regionseinstellungen
- macOS: Bei großen Karten geht nicht mehr der Speicher aus

### New features

- Windows and Linux: modern FlatLaf look-and-feel, light or dark following the operating system setting; macOS keeps its native look. Options > General > Look and feel switches to Light, Dark or the old System look (requires restart) (#263)
- View > POIs… shows all POIs of the chosen categories on the map, such as every bank or toilet in view, from the offline POI data or the displayed offline map; they stay while you edit the route, show their name on hover, and the map's context menu adds one to the position list (#434)
- View > Show Other Position Lists and a button next to the position list switch off drawing the file's other position lists on the map, e.g. the thousands of daily tracks of a Google Timeline export
- CSV and Excel import: a title row above the actual column headers is skipped, and a single column holding "latitude,longitude" is read when there is no separate latitude/longitude column (#318)

### Changes

- Windows with display scaling above 100 %: text and icons follow the display scale again instead of being scaled twice, and the map is sharp instead of blurred; macOS Retina and Linux HiDPI get the sharp map too. The font size setting added in 3.7 is therefore removed from Options (#442, #449)
- macOS: RouteConverter may use up to a quarter of the Mac's memory instead of a fixed 1 GB, like on Windows, so large maps and long sessions no longer run out of memory (#352)
- Windows and Linux: sharper toolbar and menu icons on scaled displays; disabled menu items show greyed icons (#284)
- Linux on a scaled GNOME or KDE desktop: menus, map and icons follow the display scale, and dark mode follows the desktop setting
- Linux: the RouteConverter jar tells which Java version to install instead of failing silently on a Java that is too old
- The bundled Java is updated to 21.0.13 and no longer trusts the eMudhra emSign and Sectigo AAA Certificate Services roots that forged certificates for any host chain up to (CVE-2026-111943)

### Fixes

- Excel (.xls/.xlsx): sorting, reverting, moving and removing positions, Save as, Split, New position list and deleting a list are saved correctly; before, the saved file could keep the old order, lose positions, bring a deleted list back, leave a position without coordinates or gain an empty column from another file (#338, #339, #340, #341)
- Windows: dates, times and numbers follow the regional settings again — the 3.7 installer bundled a Java runtime without locale data (#415, #470)
- Map and theme selection lists: typing a letter or clicking the separator line no longer crashes the app; typing a letter jumps to the next map or theme whose name starts with it (#350)
- Fast mouse-wheel zooming on the map no longer crashes the app (#321)
- A position list with a latitude beyond ±90° or a longitude beyond ±180° no longer crashes the map; such positions are drawn at the edge of the map (#354)
- Typing a longitude, latitude, elevation, speed, date or time the positions table can't understand shows a message and keeps the old value instead of crashing; a date and time without seconds such as "2026-08-18 10:00" is accepted (#294)
- Maps dialog: selecting a map with no known extent, or a `.map` file that isn't a valid offline map (e.g. a failed download), no longer crashes the app; invalid files are no longer listed (#303, #323)
- Browse: selecting a route while the route list reloads no longer crashes the app (#351)
- Pressing the context-menu key in a table before any mouse click no longer crashes the app; the menu opens below the selected cell (#324)
- Map context menu: Delete works on the point you clicked and is enabled when it applies; in 3.7 it used an earlier click point (#441)
- Save as keeps typed file names that contain a dot, and suggested file names are no longer cut at 64 characters (#287)
- Adding or moving a position on the map snaps it to a road the selected travel mode may use: with a bike profile a position on a cycleway stays there instead of jumping to the road next to it
- Find places in the downloaded offline POI data works again: it finds matches with the current POI downloads, also while an online map is displayed, and ignores the case of umlauts — "überseering" finds "Überseering" (#276, #277, #278)
- Routing: when a route segment takes too long or no route is found, a notification says how many segments failed and with which routing service; segments without a route are drawn as straight lines (#317)
- Maps and Downloads dialogs: with a sorted table, selecting, displaying, stopping, restarting or removing acts on the row you selected, not another one (#333)
- Unchanged downloads such as the map and routing catalogs are no longer downloaded again on every start (#440)
- If the online map you used last has been removed from the catalog, RouteConverter tells you once that it switched to OpenStreetMap (#320)
- Undo/Redo: clicking into a cell of the positions table and leaving it unchanged, or typing something invalid, no longer adds a step or marks the file modified (#309, #311)
- Logs, error reports and crash reports no longer contain API keys, session tokens or other credentials, including those embedded in tile or routing-service URLs (#280, #296, #305)
- Automatic geocoding no longer calls Google when no Google API key is set (#288)
- A tile server API key holding a whole URL no longer throws an error for every map tile (#295)
- Windows: Paste no longer stays disabled after positions were copied in a second RouteConverter window (#360)
- macOS: opening a route no longer fits the map one zoom level too close (#274)
- macOS: the downloaded GPSBabel is made executable; before, formats read through GPSBabel failed when no other GPSBabel was installed
- Hover coordinates on the map show at start when the option is on, not only after switching it off and on (#443)
- Login dialog: the messages say they ask for the RouteConverter service account, not the forum account, and point to the Register tab; registering requires a password of at least 8 characters, matching what the server accepts (#319)
- The bundled Java reads GPX and KML files in Japanese, Chinese, Hebrew, Arabic and Thai encodings instead of garbling their names
- Linux Flatpak: starts on Wayland desktops, keeps settings and maps across restarts, and opens help, web pages and mail in the desktop's browser and mail program

### Upgrade notes

- Options: the font size setting from 3.7 is gone; text follows the Windows display scale. If you raised the font size in 3.7, check the display scale in Windows Settings instead.
- Windows and Linux start with the new FlatLaf look; Options > General > Look and feel > System restores the previous look.

## 3.7 — 2026-10-10

**GitHub Release:** https://github.com/cpesch/RouteConverter/releases/tag/3.7

### Highlights (EN)

RouteConverter 3.7 reads Google Maps Timeline exports straight from your phone and adds the RTZ route format used by ship navigation systems. GPX track segments now survive reading and writing and show up as gaps on the map and in the elevation profile, and ascent/descent totals are no longer inflated by GPS elevation noise. You can select and delete pauses, set the font size of the user interface, and see on the map where maps, routing, elevation and POI data are available. On the fix side, the app starts again on macOS 15 and earlier, starts faster on Windows, follows your regional date and time settings, and stays responsive when you select thousands of positions. New ways to install: a Debian/Ubuntu package and a Homebrew cask.

### Was ist neu (DE)

RouteConverter 3.7 liest Google-Maps-Zeitachsen direkt vom Smartphone und kennt das RTZ-Routenformat der Schiffsnavigation. Segmente in GPX-Tracks bleiben beim Lesen und Schreiben erhalten und erscheinen als Lücke auf der Karte und im Höhenprofil; GPS-Höhenrauschen bläht die Summen für Anstieg und Abstieg nicht mehr auf. Neu sind außerdem: Pausen auswählen und löschen, eine einstellbare Schriftgröße für die Oberfläche und eine Kartenansicht, die zeigt, wo Karten, Routing-, Höhen- und POI-Daten verfügbar sind. Behoben: Auf macOS 15 und älter startet die App wieder, unter Windows startet sie schneller, Datum und Uhrzeit folgen den Regionseinstellungen, und auch bei tausenden ausgewählten Positionen bleibt sie flüssig. Neu zu installieren als Debian/Ubuntu-Paket und über Homebrew.

### New features

- Google Maps Timeline: reads the on-device exports from the Google Maps app (`location-history.json` / `Timeline.json`) without dropping points (#351)
- RTZ route exchange format (IEC 61174, used by ECDIS ship navigation): read for everyone, write for sponsors
- GPX track segments are preserved when reading and writing. The map and the elevation profile leave a gap where a segment ends, and the time across the gap no longer counts toward the duration
- Select and delete pause positions (speed 0), optionally shifting the times of the following positions so the track runs on without the pauses (#333)
- Font-size setting for the user interface; on Windows the default follows the display scaling (#335, #338)
- Coverage overlay (View menu): shows on the map where maps, routing, elevation and POI data are available
- Command line: new `convert` command with explicit source/target formats, a one-line JSON result and distinct exit codes
- New ways to install: `RouteConverterLinux.deb` for Debian/Ubuntu with bundled Java, a Homebrew cask for macOS (`brew install --cask cpesch/routeconverter/routeconverter`), and a `.sha256` checksum next to every download
- The update dialog opens a release page with context instead of the raw download directory, uses buttons instead of links, nudges harder on very old versions and shows an end-of-life notice for Java 8 and RouteConverter 2.x
- Support RouteConverter: About dialog and Help menu with Donate, a gentle reminder after 100 and 500 starts, and a dialog explaining sponsor features when you try one

### Changes

- Ascent and descent totals ignore elevation changes below 5 m, which suppresses GPS noise; totals are lower than before and closer to other tools (#409)

### Fixes

- macOS: the app runs on macOS 11 and later again. 3.6 through 3.6.5 were built against macOS 26 by mistake, so on macOS 15 (Sequoia) and earlier the icon appeared crossed out and greyed and the app would not start at all (#393, thanks Edgar Kraus)
- Dates and times now follow the system's region settings instead of a 12-hour, month-first format (#415, thanks xyzlabc)
- BRouter kept using routing data downloaded once and never refreshed it, so roads that had reopened since stayed blocked (Blue Ridge Parkway); routing data older than 7 days is now downloaded again. Offline routing also skips a downloaded area that has no roads for the route (#423, thanks Kumba42)
- Windows: the program no longer unpacks 60 MB on every start, which made startup slow (#372)
- Windows Portable: the launcher could not start the program (#373)
- Selecting or deselecting many positions froze the program; drawing large tracks, routes and waypoint lists on the map is faster (#356)
- Copy and paste garbled descriptions with umlauts and other non-ASCII characters (#340)
- "Complete coordinates" overwrote positions that already had coordinates (#339)
- Microsoft Flight Simulator flight plans (.pln): altitudes are read and written in feet, as MSFS stores them. Before, a cruise waypoint at FL360 showed as 36,000 m instead of 10,973 m, and .pln files written by earlier versions carry meters in the feet field — re-export them to fix their altitudes (#417)
- OutdoorActive maps showed no tiles (#395)
- The world-map background left a grey hole after startup (#376)
- BRouter defaulted to the slow "moped" profile (#341)
- Downloads: an interrupted download that was resumed could replace a good local file with a truncated one (#383), temporary files were left behind (#342), the download table could freeze, the remaining size counted only one routing area, and a timeout was reported as "offline"
- With Arabic or Persian language settings, times were written with Eastern Arabic digits, so other programs could not read the files
- With Turkish language settings, file types were not recognized
- Some large files (for example a 6.7 MB `.hst` track) were read as empty (regression in 3.6)
- Dragging a position on the map follows the cursor again and grabs it at the pin tip
- Deleting many positions at once is much faster
- Running out of memory while inserting a route with GraphHopper is reported instead of failing silently (#337)
- Failed elevation lookups are reported instead of skipped silently, and Google is available again as elevation fallback

### Known issues

- Windows with display scaling above 100%: text and icons are not rendered at native resolution; use the new font-size setting to enlarge the text (#343)

### Downloads

| OS | File | URL |
|---|---|---|
| Windows (includes JRE) | `RouteConverterWindows.exe` | https://releases.routeconverter.com/latest/RouteConverterWindows.exe |
| Windows (Portable, includes JRE) | `RouteConverterPortable.paf.exe` | https://releases.routeconverter.com/latest/RouteConverterPortable.paf.exe |
| Linux | `RouteConverterLinux.jar` | https://releases.routeconverter.com/latest/RouteConverterLinux.jar |
| Linux (Debian/Ubuntu package, includes JRE) | `RouteConverterLinux.deb` | https://releases.routeconverter.com/latest/RouteConverterLinux.deb |
| Mac (Intel x64) | `RouteConverterMac-x64-app.zip` | https://releases.routeconverter.com/latest/RouteConverterMac-x64-app.zip |
| Mac (Apple Silicon aarch64) | `RouteConverterMac-aarch64-app.zip` | https://releases.routeconverter.com/latest/RouteConverterMac-aarch64-app.zip |
| Mac (Homebrew) | `brew install --cask cpesch/routeconverter/routeconverter` | https://github.com/cpesch/homebrew-routeconverter |
| CmdLine | `RouteConverterCmdLine.jar` | https://releases.routeconverter.com/latest/RouteConverterCmdLine.jar |
| TimeAlbumPro (Win, includes JRE) | `TimeAlbumProWindows.exe` | https://releases.routeconverter.com/latest/TimeAlbumProWindows.exe |
| TimeAlbumPro (Linux) | `TimeAlbumProLinux.jar` | https://releases.routeconverter.com/latest/TimeAlbumProLinux.jar |
| TimeAlbumPro (Mac Intel x64) | `TimeAlbumProMac-x64-app.zip` | https://releases.routeconverter.com/latest/TimeAlbumProMac-x64-app.zip |
| TimeAlbumPro (Mac Apple Silicon aarch64) | `TimeAlbumProMac-aarch64-app.zip` | https://releases.routeconverter.com/latest/TimeAlbumProMac-aarch64-app.zip |
| Archive | All artefacts for 3.7 | https://releases.routeconverter.com/previous-releases/3.7/ |
| API docs | Aggregated Javadoc (always current release) | https://static.routeconverter.com/javadoc/ |

Every artefact has a `<file>.sha256` checksum next to it.

### Acknowledgements

- Bug reports: Edgar Kraus, Kumba42, xyzlabc, and the forum and support threads behind #333, #335, #356, #372, #395 and #409
- Translators: the Crowdin community

## 3.6 — 2026-08-23

**GitHub Release:** https://github.com/cpesch/RouteConverter/releases/tag/3.6

### Highlights (EN)

RouteConverter 3.6 adds read and write support for the Columbus Fusion track format and the Columbus GNSS GPX extensions — device-local timestamps, waypoint/POI/parking tags, 3-axis acceleration, and real fix-quality/HDOP values that feed new position-list columns (Heading, HDOP, Quality, acceleration). The Browse panel gains distance and duration columns, and every position list stays visible on the map while you edit one. The bundled JavaHelp is replaced by web-based help, and selecting redundant positions on very large tracks is now near-instant and can be cancelled.

### New features

- Added Columbus Fusion track format (Type=GNSS, GNSS with satellite info, GNSS+IMU, IMU) with device-local timestamps, waypoint/POI/parking tags, and 3-axis acceleration
- Added Columbus GNSS GPX support: course/hdop extensions, correct km/h speed for current firmware, cb: namespace extensions and standard hdop for new firmware
- Added position list columns: Heading, HDOP, Quality, acceleration (ax/ay/az) — hidden by default, enable via the column header context menu
- Added Parking count and POI count to the track description (TimeAlbum Pro)
- Elevation, heading, HDOP and acceleration are shown with two decimal places
- NMEA: GGA fix quality and HDOP are now read and written; GPX fix element and Columbus Type 1 VALID column map to the quality attribute
- Added distance and duration columns to the Browse panel for comparing routes at a glance
- All position lists stay visible on the map while you edit one: the other routes, tracks and waypoints are drawn in a subdued, read-only shade
- Added a Mapbox access token field (Options → API Keys) so the Mapbox Satellite layer works with your own token
- Replaced the bundled JavaHelp with web-based help: F1 and the "?" buttons open the matching page in your browser
- Added "Departure time" (Times menu) to fill each position's arrival time from a departure time
- Added "Insert positions" at a fixed interval along a straight line
- Added a "Download POI data" checkbox with remaining-size display and support for the newest POI catalog (v4)
- Added support for current Google Maps URL formats (place links, ?q=, short links) when importing
- Added opt-in anonymous telemetry and crash diagnostics (off by default)
- macOS: files can be opened directly with RouteConverter ("Open with")

### Fixes

- Map view (and profile view) could permanently stop updating after appending several files in quick succession; a race between the background map-update queue and newly loaded files could misclassify a pure append as a mid-list edit, desyncing the map from the position list and crashing the update worker (TimeAlbum Pro)
- Opening a file while a long route was still being routed left the map empty for minutes: the discarded route kept calculating leg after leg on the single map-update thread and the new file's rendering had to wait behind it; replacing the route now cancels the in-flight rendering at the next leg
- Opening a route with thousands of positions froze the map for minutes: every straight-line segment was added to the map as a separate AWT event with its own redraw cycle; the straight-line preview is now added in a single batch
- A waypoint list containing a single position without coordinates showed no waypoint markers at all on the map; positions without coordinates are now skipped instead of suppressing every marker
- Selecting redundant positions on a track with tens of thousands of points is now near-instant and can be cancelled (Douglas-Peucker runs off the UI thread)
- F1 over an open menu now opens the help topic of the highlighted menu item instead of the focused panel
- A background position augmentation could crash when the position list shrank mid-run (IndexOutOfBoundsException)
- The world-map background is now shown under any displayed map, not only Mapsforge
- The online map is restored correctly on startup
- Mapsforge map popups (New/Delete) now trigger on press+release and use the correct focus context
- BRouter: fixed a crash when connecting a freshly added position, an unexpected fallback travel mode, and stale segment/lookup data that did not refresh
- Legacy ANSI-encoded KML/GPX files are now decoded correctly instead of showing mojibake
- OpenStreetMap tiles now send a policy-compliant User-Agent
- The color picker no longer janks and colors can be reset to their defaults
- The Java-update dialog no longer points to an outdated version
- Updated translations (including Chinese, French and Spanish)

## 3.5 — 2026-07-03

**GitHub Release:** https://github.com/cpesch/RouteConverter/releases/tag/3.5

### Highlights (EN)

RouteConverter 3.5 is a trust-and-stabilisation release. The Windows
installers and the standalone Java artifacts are now **code-signed** via the
SignPath Foundation, so Windows SmartScreen and Defender stop warning about
them. The runtime moves to **Java 21** (bundled JRE and minimum requirement),
the macOS bundle now launches cleanly on Apple Silicon, and a broad round of
download-integrity, background-map, and file-format fixes lands. No new
end-user features this time — POI lookup arrived in 3.4.

### Was ist neu (DE)

RouteConverter 3.5 ist ein Vertrauens- und Stabilisierungs-Release. Die
Windows-Installer und die eigenständigen Java-Artefakte sind jetzt über die
SignPath Foundation **signiert**, sodass Windows SmartScreen und Defender
keine Warnung mehr zeigen. Die Laufzeit wechselt auf **Java 21** (gebündelte
JRE und Mindestanforderung), das macOS-Bundle startet nun sauber auf Apple
Silicon, und zahlreiche Korrekturen bei Download-Integrität, Hintergrundkarte
und Dateiformaten kommen hinzu. Keine neuen Endnutzer-Funktionen — POI-Suche
kam mit 3.4.

### New features

- Crash / init diagnostics: the unhandled-error dialog shows the full
  root-cause chain, background-map load failures are logged with a
  startup-complete marker, and the error-report log is cleared after a
  successful send.

### Changes

- **Code signing:** Windows installers and Java artifacts are signed via the
  SignPath Foundation (Authenticode / jar signature); the certificate is held
  in SignPath's HSM and CI never holds it.
- **Java 21:** minimum runtime and bundled JRE move from 17 to 21.
- Windows installers merge the former Bundle + OpenSource builds into one
  installer per product; the standalone macOS `.jar` is no longer published.
- Download and release links now point to `releases.routeconverter.com`.
- Stripped bundled-JRE module set extended (`jdk.net` for httpclient5 5.6,
  `jdk.management`) to prevent `NoClassDefFound` on the minimised runtime.

### Fixes

- macOS: the bundle self-dequarantines so the signed JRE launches on Apple
  Silicon (no more `Killed: 9`).
- Downloads: SHA-1 is treated as authoritative and mtime is ignored when the
  SHA-1 is known; a "locally later than remote" file no longer masks a SHA-1
  mismatch; an outdated file drops its ETag so the re-download is
  unconditional (#106).
- BRouter: outdated cached `.rd5` segments are removed (lookup v11).
- Background world map installs without racing map-view creation (fixes the
  intermittent blank background map).
- KML: geometry-less placemarks are skipped (Kml21 / Kml22Beta).
- GPX: OsmAnd extensions bind as global elements and the TrekBuddy
  `ObjectFactory` is registered (fixes extension binding failures).
- Reverted geojson-jackson 3.0 → 1.14 (3.0 broke GeoJSON read/write).
- gpsbabel Extract receives its fragments; no more spurious "null bytes" log
  when the content length is unknown.

### Known issues

(None reported at release time.)

### Upgrade notes

- **Java runtime requirement is now 21 or later** (was 17). The bundled
  installer ships a JRE 21; if you run the standalone jar on your own JVM,
  upgrade to Java 21+.
- Settings + saved routes carry over from 3.4 unchanged.

### Downloads

| OS | File | URL |
|---|---|---|
| Archive | All artefacts for 3.5 | https://releases.routeconverter.com/previous-releases/3.5/ |
| API docs | Aggregated Javadoc (always current release) | https://static.routeconverter.com/javadoc/ |

### Acknowledgements

- Full merged-PR list: see the GitHub Release auto-notes.

## 3.4 — 2026-06-07

**GitHub Release:** https://github.com/cpesch/RouteConverter/releases/tag/3.4

### Highlights (EN)

RouteConverter 3.4 brings Mapsforge POI lookup directly into the map view —
the existing Online Services panel now includes Mapsforge / OpenAndroMaps
POI databases and a Mapsforge geocoding service in FindPlace. The Find
Places dialog has been rebuilt with a sortable table, queries every
configured geocoding service in parallel, and shows the category and type
of each POI in a dedicated column. Under the hood the build moves to
Java 21 and the third-party repository now lives at
`mvn.routeconverter.com`. Plus the usual round of fixes — timezone
handling for tracks with an offset, WBT-202 tracks that start at zero
distance, stale-download avoidance, and a number of smaller UI polish
items.

### Was ist neu (DE)

RouteConverter 3.4 holt das Mapsforge-POI-Lookup direkt in die Kartenansicht:
Die Online Services nutzen jetzt Mapsforge- und OpenAndroMaps-POI-Datenbanken
sowie einen Mapsforge-Geocoding-Dienst in FindPlace. Der Find-Places-Dialog
wurde neu aufgebaut — sortierbare Tabelle, parallele Abfrage aller
konfigurierten Geocoding-Dienste, eigene Spalte für Kategorie und Typ jedes
POIs. Unter der Haube läuft der Build mit Java 21, das Drittanbieter-Repo
liegt jetzt auf `mvn.routeconverter.com`. Dazu die üblichen Korrekturen:
Zeitzonen mit Offset, WBT-202-Tracks mit Null-Distanz am Anfang,
Stale-Download-Vermeidung und einige kleinere UI-Verbesserungen.

### New features

- Mapsforge / OpenAndroMaps POI lookup, integrated into the Online Services panel.
- Read Mapsforge POI databases.
- Mapsforge geocoding service for FindPlace.
- FindPlace dialog: JTable replaces JList, queries all geocoding services
  in parallel, shows every matched position.
- POI category and type shown in a dedicated column.
- Catalog tooling driven by `datasource <source>`: `ScanWebsite`,
  `MirrorCatalog`, `CatalogMirrorApp`.

### Changes

- Third-party Maven artefacts are now served from `mvn.routeconverter.com`
  (was the legacy SVN-hosted repo).
- "Find places" opens with Cmd-F on macOS.
- Default scan directory no longer includes the directory RouteConverter
  was started from (avoids accidental large scans when launched from a
  data dir).

### Fixes

- Tracks with a non-UTC timezone offset are no longer converted to the
  wrong UTC time (#99, thanks @lundefugl).
- WBT-202 tracks that start at zero distance no longer fail validation
  (#100, thanks @kimmerin — first contribution).
- NPE when positions have no coordinates.
- Stale downloads avoided.
- Theme styles preserved across theme switching.
- Infinite loops when collecting files.
- Duplicate menu entries.
- Comparator contract violation.
- Non-visible layers filtered out.
- Files.walk() wrapped in try-with-resources.
- Java 17 Windows pipeline stabilised.

### Known issues

(None reported at release time.)

### Upgrade notes

- Java runtime requirement stays at 17 or later (bundled installer
  ships a JRE).
- Settings + saved routes carry over from 3.3 unchanged.

### Downloads

| OS | File | URL |
|---|---|---|
| Archive | All artefacts for 3.4 | https://releases.routeconverter.com/previous-releases/3.4/ |
| API docs | Aggregated Javadoc (always current release) | https://static.routeconverter.com/javadoc/ |

### Acknowledgements

- @lundefugl (#99) — timezone fix.
- @kimmerin (#100, first contribution) — WBT-202 zero-distance validation fix.
- Full merged-PR list: see the GitHub Release auto-notes.
