package dev.xkaper.tagalong.core.ndef

import dev.xkaper.tagalong.core.ndef.FieldId.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class NdefTest {
    private val fixture: ByteArray = File("../../fixtures/studio-guest-ntag215.hex").readLines()
        .filter(String::isNotBlank).map { it.hexToBytesOrNull()!! }.reduce(ByteArray::plus)

    @Test fun `fixture holds three records of 29, 94 and 31 bytes, 157 used`() {
        assertEquals(540, fixture.size)
        val found = Tlv.find(fixture.copyOfRange(16, 16 + 504))!!
        assertEquals(157, found.usedBytes)
        val records = NdefCodec.parse(found.message)
        assertEquals(listOf(29, 94, 31), records.map { it.encodedSize })
        assertEquals(157, TagSize.usedBytes(records))
        assertEquals("NTAG215", TagSize.smallestNtag(157)!!.first)
        val drafts = records.map { RecordCodec.decode(it)!! }
        assertEquals(listOf(RecordType.Link, RecordType.Wifi, RecordType.Text), drafts.map { it.type })
        assertEquals(listOf("fernstudio.example/guest", "Fern Studio Guest", "Ask at the desk for help"), drafts.map(RecordCodec::summary))
        assertArrayEquals(found.message, NdefCodec.encode(records))
    }

    private val samples = listOf(
        Draft.of(RecordType.Link, Url to "https://fernstudio.example/guest"),
        Draft.of(RecordType.Wifi, Network to "Fern; Guest", Password to "p:a;ss,word\\1", Security to "WPA2"),
        Draft.of(RecordType.Contact, Name to "Mira Okafor", Organization to "Fern, Studio; Ltd", JobTitle to "Plant care", Phone to "+15550100",
            Email to "mira@fern.example", Website to "https://fern.example", Address to "1 Mill Rd", Note to "Line one\nLine two"),
        Draft.of(RecordType.Text, Text to "Grüße, 你好 🌿", Language to "de"),
        Draft.of(RecordType.Email, Email to "hi@fern.example", Subject to "Hello & hi", Body to "50% off?\nYes"),
        Draft.of(RecordType.Message, Phone to "+15550100", Body to "On my way + soon"),
        Draft.of(RecordType.Call, Phone to "+15550100"),
        Draft.of(RecordType.VideoCall, Url to "https://meet.google.com/abc-defg-hij"),
        Draft.of(RecordType.SocialProfile, Service to "Instagram", Username to "fern.studio"),
        Draft.of(RecordType.WebSearch, Query to "how to water ferns & moss"),
        Draft.of(RecordType.Location, Latitude to "59.9139", Longitude to "10.7522"),
        Draft.of(RecordType.Address, Address to "1 Mill Rd, Harbor"),
        Draft.of(RecordType.Directions, Destination to "Harbor St 4", TravelMode to "walking"),
        Draft.of(RecordType.NearbySearch, Query to "coffee"),
        Draft.of(RecordType.FileLink, Url to "https://fern.example/menu.pdf"),
        Draft.of(RecordType.Photo, Url to "https://fern.example/a/leaf.jpg"),
        Draft.of(RecordType.Video, Url to "https://youtu.be/abc123"),
        Draft.of(RecordType.PayLink, Url to "https://paypal.me/fern"),
        Draft.of(RecordType.Crypto, Currency to "bitcoin", Address to "bc1qexample", Amount to "0.01"),
        Draft.of(RecordType.ReviewLink, Url to "https://search.google.com/local/writereview?placeid=abc"),
        Draft.of(RecordType.CalendarEvent, Title to "Repotting; day", Start to "2026-03-14T09:30", End to "2026-03-14T11:00", Place to "Studio, 2nd floor", Note to "Bring pots"),
        Draft.of(RecordType.EmergencyInfo, Name to "Mira Okafor", BloodType to "O+", Allergies to "Nuts", EmergencyContact to "+15550101"),
        Draft.of(RecordType.Bluetooth, MacAddress to "AA:BB:CC:11:22:33", DeviceName to "Desk speaker"),
        Draft.of(RecordType.OpenApp, AppPackage to "com.example.music"),
        Draft.of(RecordType.Task, TaskJson to """{"i":"1","n":"Bedtime","s":[]}"""),
        Draft.of(RecordType.Webhook, Url to "https://fern.example/hook", Method to "PUT"),
        Draft.of(RecordType.CustomUri, Uri to "spotify:track:123"),
        Draft.of(RecordType.Mime, MimeType to "application/x-fern", HexData to "00FF10"),
    )

    @Test fun `every record type survives encode and decode`() {
        for (d in samples) {
            assertEquals("problems in ${d.type}", emptySet<FieldId>(), RecordCodec.problems(d))
            val message = NdefCodec.encode(listOf(RecordCodec.encode(d)))
            assertEquals(d, RecordCodec.decode(NdefCodec.parse(message).single()))
        }
        // The 29th, "From a QR code", becomes whatever the code held.
        assertEquals(RecordType.entries.toSet() - RecordType.FromQr, samples.map { it.type }.toSet())
        assertEquals(29, RecordType.entries.size)
        val qr = Draft.of(RecordType.FromQr, Content to "https://fern.example/x")
        assertEquals(RecordType.Link, RecordCodec.decode(RecordCodec.encode(qr))!!.type)
    }

    @Test fun `known bytes for a uri and a text record`() {
        assertEquals("D101085504666572 6E2E6578".replace(" ", ""),
            NdefCodec.encode(listOf(UriRecord.encode("https://fern.ex"))).toHex())
        assertEquals("D10105540265 6E4869".replace(" ", ""), NdefCodec.encode(listOf(TextRecord.encode("Hi"))).toHex())
    }

    @Test fun `security choices that the standard lacks are written as WPA2`() {
        for (choice in listOf("WPA3", "WPA2 and 3")) {
            val d = Draft.of(RecordType.Wifi, Network to "n", Password to "password", Security to choice)
            assertEquals("WPA2", RecordCodec.decode(RecordCodec.encode(d))!![Security])
        }
        val open = Draft.of(RecordType.Wifi, Network to "n", Security to "Open")
        assertEquals(open, RecordCodec.decode(RecordCodec.encode(open)))
    }

    @Test fun `every cut of a valid message fails cleanly`() {
        val message = NdefCodec.encode(samples.map(RecordCodec::encode))
        for (n in 1 until message.size) assertThrows(NdefFormatException::class.java) { NdefCodec.parse(message.copyOf(n)) }
    }

    @Test fun `random bytes never crash the parsers`() {
        val random = java.util.Random(7)
        repeat(20_000) {
            val bytes = ByteArray(random.nextInt(80)).also(random::nextBytes)
            try { NdefCodec.parse(bytes).forEach { r -> RecordCodec.decode(r)?.let(RecordCodec::summary) } } catch (_: NdefFormatException) {}
            try { Tlv.find(bytes) } catch (_: NdefFormatException) {}
            for (mime in listOf(WifiConfig.MIME, BluetoothOob.MIME, VCard.MIME, Calendar.MIME))
                RecordCodec.decode(NdefRecord(Tnf.MIME, mime.encodeToByteArray(), bytes))
            for (t in listOf("U", "T")) RecordCodec.decode(NdefRecord(Tnf.WELL_KNOWN, t.encodeToByteArray(), bytes))
        }
    }

    @Test fun `huge declared length is refused`() {
        assertThrows(NdefFormatException::class.java) { NdefCodec.parse("C101FFFFFFFF55".hexToBytesOrNull()!!) }
    }

    @Test fun `tasks and webhooks use the domain of the app`() {
        val task = RecordCodec.encode(Draft.of(RecordType.Task, TaskJson to "{}"))
        assertEquals("dev.xkaper.tagalong:task", task.typeName); assertEquals(Tnf.EXTERNAL, task.tnf)
        val hook = RecordCodec.encode(Draft.of(RecordType.Webhook, Url to "https://a.example", Method to "POST"))
        assertEquals("dev.xkaper.tagalong:webhook", hook.typeName)
        assertEquals(listOf(RecordType.Task, RecordType.Webhook), NdefCodec.parse(NdefCodec.encode(listOf(task, hook))).map { RecordCodec.decode(it)!!.type })
        // The same record under any other domain belongs to somebody else.
        assertNull(RecordCodec.decode(NdefRecord(Tnf.EXTERNAL, "other.example:task".encodeToByteArray(), task.payload)))
    }

    @Test fun `split records are joined`() {
        val bytes = "B1010254 0065 5600 0248 69".replace(" ", "").hexToBytesOrNull()!!
        val r = NdefCodec.parse(bytes).single()
        assertEquals("T", r.typeName)
        assertEquals("00654869", r.payload.toHex())
    }

    @Test fun `long messages use the three byte length`() {
        val records = listOf(TextRecord.encode("x".repeat(400)))
        val wrapped = Tlv.wrap(NdefCodec.encode(records))
        assertEquals(TagSize.usedBytes(records), wrapped.size)
        val found = Tlv.find(wrapped + ByteArray(20))!!
        assertEquals(records, NdefCodec.parse(found.message))
        assertEquals(wrapped.size, found.usedBytes)
    }

    @Test fun `factory lock control block is kept`() {
        val factory = "0103A00C340300FE".hexToBytesOrNull()!!
        assertEquals("0103A00C34", Tlv.keepablePrefix(factory).toHex())
        assertEquals("", Tlv.keepablePrefix("0300FE".hexToBytesOrNull()!!).toHex())
    }

    @Test fun `reserved bytes are found only where they are`() {
        val factory = "0103A00C34".hexToBytesOrNull()!! // Page A of 16 bytes: byte 160, right behind the user memory of an NTAG213.
        assertFalse(Tlv.hasReserved(factory, 16, 160)); assertTrue(Tlv.hasReserved(factory, 16, 161))
        val memory = "000203620404".hexToBytesOrNull()!! // 4 bytes from byte 98 on.
        assertTrue(Tlv.hasReserved(memory, 16, 100)); assertFalse(Tlv.hasReserved(memory, 16, 98)); assertFalse(Tlv.hasReserved(memory, 102, 200))
        assertFalse(Tlv.hasReserved(ByteArray(0), 0, 999)); assertFalse(Tlv.hasReserved("01".hexToBytesOrNull()!!, 0, 999))
    }

    @Test fun `problems are found`() {
        assertEquals(setOf(Url), RecordCodec.problems(Draft.of(RecordType.Webhook, Url to "http://a.example", Method to "POST")))
        assertEquals(setOf(Password), RecordCodec.problems(Draft.of(RecordType.Wifi, Network to "a", Password to "short", Security to "WPA2")))
        assertEquals(setOf(Latitude), RecordCodec.problems(Draft.of(RecordType.Location, Latitude to "91", Longitude to "0")))
        assertEquals(setOf(Url), RecordCodec.problems(Draft.of(RecordType.Link, Url to "not a link")))
    }

    @Test fun `qr codes and back`() {
        val d = QrContent.toDraft("WIFI:T:WPA;S:Fern\\;Guest;P:a\\:b\\\\cdefgh;;")
        assertEquals("Fern;Guest", d[Network])
        assertEquals("a:b\\cdefgh", d[Password])
        assertEquals(d, QrContent.toDraft(QrContent.fromRecord(RecordCodec.encode(d))!!))
        assertEquals(RecordType.Text, QrContent.toDraft("just words").type)
    }

    @Test fun `csv columns become records`() {
        val table = Csv.parse("page,box\r\nfernstudio.example/b/1,\"Winter, coats\"\r\nfernstudio.example/b/2,\"Say \"\"hi\"\"\"\n\n")
        assertEquals(listOf("page", "box"), table.header)
        assertEquals(2, table.rows.size)
        val map = CsvMapper.guess(table)
        assertEquals(listOf(RecordType.Link, RecordType.Text), map.map { it.type })
        val drafts = CsvMapper.drafts(table.rows[0], map)
        assertEquals("Winter, coats", drafts[1][Text])
        assertEquals("Say \"hi\"", table.rows[1][1])
        assertEquals(emptyList<Int>(), CsvMapper.badRows(table, map))
        assertEquals(listOf(0), CsvMapper.badRows(Csv.parse("a,b\nnot ok,"), listOf(ColumnMapping(0, RecordType.Link, Url))))
        assertEquals(listOf("a", "b"), Csv.parse("a;b\n1;2").header)
    }
}
