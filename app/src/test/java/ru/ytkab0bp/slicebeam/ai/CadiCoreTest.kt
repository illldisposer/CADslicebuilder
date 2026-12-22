package ru.ytkab0bp.slicebeam.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cadi 1.5: sentences, command language, solids, recognition and colours. */
class CadiCoreTest {
    @Test fun sentences() {
        val cases = listOf(
 "macht das Bauteil 3 Schichten kleiner" to "Höhe (Z) −0,6 mm (3 Schichten)",
 "mach es zwei Schichten höher" to "Höhe (Z) +0,4 mm (2 Schichten)",
 "mach es eine Schicht dünner" to "Höhe (Z) −0,2 mm (1 Schicht)",
 "schneide 3 Schichten oben ab" to "Ausschneiden Z 0,6 mm (quer durch, längs durch, oben)",
 "färbe die erste Schicht rot" to "Erste Schicht in Rot",
 "färbe die dritte, vierte und fünfte Schicht blau" to "Schicht 3 bis 5 in Blau",
 "die letzte Schicht in weiß" to "Letzte Schicht in Weiß",
 "ganz oben eine andere Farbe" to "ASK","ich möchte eine andere Farbe in der ersten Schicht" to "ASK",
 "ganz oben in grün färben" to "Letzte Schicht in Grün",
 "färbe mir nur diese eine Seite rot" to "Die dir zugewandte Seite in Rot",
 "färbe die linke Seite mit Filament 2" to "Seite links in Filament 2",
 "färb die Oberseite schwarz" to "Seite oben in Schwarz",
 "die ersten 4 Schichten in gelb" to "Die ersten 4 Schichten in Gelb",
 "die letzten zwei Schichten orange" to "Die letzten 2 Schichten in Orange",
 "Schicht 3 bis 7 in rot" to "Schicht 3 bis 7 in Rot","Schicht 5 in Farbe 3" to "5. Schicht in Filament 3",
 "erste und letzte Schicht rot" to "Letzte Schicht in Rot|Erste Schicht in Rot",
 "färbe das ganze Teil blau" to "Ganzes Teil in Blau",
 "mach das rückgängig" to "Letzte Änderung rückgängig machen","rückgängig" to "Letzte Änderung rückgängig machen",
 "auf Platz 2 ist rotes PETG eingelegt" to "Filamentplatz 2: Rot (PETG)",
 "bohr 10 mm vom linken Rand ein 5 mm Loch" to "Loch Ø5 mm, durchgehend, 10 mm von links",
 
 "bohre ein 4er Loch 8 mm tief von vorne" to "Loch Ø4 mm von vorne, 8 mm tief, mittig",
 "bohr ein 5 mm Loch" to "Loch Ø5 mm, durchgehend, mittig","Loch Ø 5 mm" to "Loch Ø5 mm, durchgehend, mittig",
 "Mach es 10 mm höher und bohr ein 5 mm Loch" to "Höhe (Z) +10 mm|Loch Ø5 mm, durchgehend, mittig",
 "erste Schicht 5 Grad heißer" to "Düse erste Schicht (°C): +5","Schichthöhe auf 0,16" to "Schichthöhe (mm): 0.16",
 "Düse auf 245 Grad" to "Düse (°C): 245","Würfel 150 mm" to "Neuer Quader 150 × 150 × 150 mm","Brim aus" to "Brim: aus")
        for ((sentence, want) in cases) {
            val got = AiCommandParser.parse(sentence)
            if (want == "ASK") assertTrue(sentence, got.single() is AiCommand.Say)
            else assertEquals(sentence, want, got.joinToString("|") { it.describe() })
        }
    }

    @Test fun clearSentences() {
        for ((s, want) in listOf("mach es 10 mm höher" to true,"3 Schichten kleiner" to true,"färbe die erste Schicht rot" to true,"rückgängig" to true,"Düse auf 245 Grad" to true,"bohr ein 5 mm Loch" to true,
   "bohr 10 mm vom linken Rand ein 5 mm Loch" to false,"mach das Loch größer aber nur oben" to false,"bau mir einen Halter für mein Handy" to false,"wie hoch ist das Teil gerade" to false,"am Ende der Platte ein Loch" to false)) assertEquals(s, want, AiCommandParser.isClear(s))
    }

    @Test fun solidsAreClosed() {
        val solids = listOf("BOX 20 30 5" to 3000.0, "RBOX 40 20 4 5" to (800 - (4 - Math.PI) * 25) * 4, "CYL 20 10" to Math.PI * 1000,
            "CONE 20 0 12" to Math.PI * 400, "CONE 0 20 12" to Math.PI * 400, "TUBE 20 16 10" to Math.PI * 360, "SPHERE 20" to 4.0 / 3 * Math.PI * 1000,
            "WEDGE 10 20 5" to 500.0, "POLY 5 0 0 30 0 30 5 5 5 5 30 0 30" to 1375.0, "LATHE 0 0 20 0 20 40 18 40 18 2 0 2" to Math.PI * (800 + 76 * 38))
        for ((text, volume) in solids) for (place in listOf("", " AT 5 -3 7 ROT 30 40 50")) {
            val r = AiCommandDsl.parseAll("MODEL t\nADD $text$place\nEND")
            assertTrue(r.errors.toString(), r.errors.isEmpty())
            val m = CadShapes.mesh((r.commands.single() as AiCommand.Build).ops[0])
            val f = AiMeshInsight.analyze(m.vertices(), m.indices())
            assertTrue(text, f.closed && f.bodies == 1)
            assertEquals(text, volume, m.volume(), volume * 0.012)
        }
        for (bad in listOf("ADD BOX 1 2", "ADD TUBE 5 9 3", "ADD POLY 3 0 0 10 10 10 0 0 10", "ADD FOO 3", "SUB BOX 1 1 1"))
            assertTrue(bad, AiCommandDsl.parseAll("MODEL x\n$bad\nEND").errors.isNotEmpty())
    }

    @Test fun recognition() {
        fun shape(t: String) = (AiCommandDsl.parse("MODEL t\nADD $t\nEND").single() as AiCommand.Build).ops[0].let { CadShapes.mesh(it) }.let { AiMeshInsight.analyze(it.vertices(), it.indices()) }
        assertEquals("Würfel", shape("BOX 20 20 20").shape)
        assertEquals("Kugel", shape("SPHERE 30").shape)
        assertEquals("Zylinder", shape("CYL 30 50").shape)
        assertEquals(1, shape("TUBE 20 10 10").tunnels)
        // A closed cavity is not a second body.
        val cube = CadShapes.mesh(CadOp("BOX", listOf(30.0, 30.0, 30.0))); val inner = CadShapes.mesh(CadOp("BOX", listOf(10.0, 10.0, 10.0), z = 10.0)).also { it.flip() }
        val v = cube.vertices() + inner.vertices()
        val hollow = AiMeshInsight.analyze(v, IntArray(v.size / 3) { it })
        assertEquals(1, hollow.bodies); assertEquals(0, hollow.tunnels)
        assertEquals(2, AiMeshInsight.trianglesFacing(cube.vertices(), cube.indices(), AiCommand.Face.RIGHT).size)
        assertEquals(AiCommand.Face.FRONT, AiMeshInsight.facing(doubleArrayOf(0.1, 0.9, -0.4)))
    }

    @Test fun commandLanguage() {
        val layers = LayerInfo(0.25, 0.2)
        fun one(s: String) = AiCommandDsl.parseAll(s, layers).commands.single().describe()
        assertEquals("Loch Ø4 mm von vorne, 8 mm tief, 6 mm von rechts, 5 mm von unten", one("HOLE 4 FRONT 8 MAX-6 MIN+5"))
        assertEquals("Höhe (Z) −0,6 mm (3 Schichten)", one("SCALE_BY Z -3L"))
        assertEquals("Letzte Schicht in Rot", one("COLOR_LAYERS -1 -1 rot"))
        assertEquals(1, AiCommandDsl.parseAll("SAY ok\nHOLE x").errors.size)
        assertEquals(listOf("18650 Maße"), AiCommandDsl.parseAll("SEARCH 18650 Maße").searches)
        assertEquals(5, layers.count(1.05))
        assertEquals(0.0 to 0.25, layers.range(1, 1, 1.05))
        assertEquals(0.85, layers.range(-1, -1, 1.05)!!.first, 1e-9)
        assertNull(layers.range(9, 9, 1.05))
    }

    @Test fun blenderScripts() {
        val r = AiCommandDsl.parseAll("SAY Mach ich.\nBLENDER_EDIT Runde Kanten\n```python\nfor i in (1, 2):\n    x = i\nSET = 3\n```\nEND_BLENDER\nCENTER")
        val s = r.commands[1] as AiCommand.Script
        assertEquals("for i in (1, 2):\n    x = i\nSET = 3", s.code)
        assertTrue(s.edit && !s.createsObject && r.commands[2] == AiCommand.Center && r.errors.isEmpty())
        assertTrue((AiCommandDsl.parse("BLENDER Vase\nx = 1\nEND_BLENDER").single() as AiCommand.Script).createsObject)
        assertEquals(1, AiCommandDsl.parseAll("BLENDER Vase\nx = 1").errors.size)
    }

    @Test fun readsStl() {
        val file = java.io.File.createTempFile("cadi", ".stl")
        CadShapes.mesh(CadOp("CYL", listOf(20.0, 10.0))).write(file)
        val (v, f) = AiMeshInsight.readStl(file.readBytes())!!
        val facts = AiMeshInsight.analyze(v, f)
        assertTrue(facts.closed)
        assertEquals("Zylinder", facts.shape)
        assertNull(AiMeshInsight.readStl(file.readBytes().copyOf(200)))
        file.delete()
    }

    @Test fun colours() {
        val slots = listOf(0x111111, 0xFFFFFF, 0xC41E3A, 0x3A6EA5)
        for ((name, slot) in listOf("schwarz" to 1, "weiß" to 2, "rot" to 3, "blau" to 4, "grün" to null)) assertEquals(name, slot, AiColors.slotFor(AiColors.find(name)!!, slots))
    }
}
