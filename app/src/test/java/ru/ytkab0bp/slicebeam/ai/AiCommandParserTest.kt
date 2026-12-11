package ru.ytkab0bp.slicebeam.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ytkab0bp.slicebeam.ai.AiCommand.Axis

class AiCommandParserTest {
    private fun p(s: String) = AiCommandParser.parse(s)

    @Test fun heightAndHole() = assertEquals(
        listOf(AiCommand.ScaleBy(Axis.Z, 10.0), AiCommand.Hole(5.0)),
        p("Mach das Teil 10 mm höher und bohr in die Mitte ein 5-mm-Loch"),
    )
    @Test fun absoluteHeight() = assertEquals(listOf(AiCommand.ScaleTo(Axis.Z, 30.0)), p("Höhe auf 30 mm"))
    @Test fun percentBigger() = assertEquals(listOf(AiCommand.ScalePercent(null, 120.0)), p("mach es 20% größer"))
    @Test fun doubleSize() = assertEquals(listOf(AiCommand.ScalePercent(null, 200.0)), p("doppelt so groß"))
    @Test fun halfWidth() = assertEquals(listOf(AiCommand.ScalePercent(Axis.X, 50.0)), p("halb so breit"))
    @Test fun centimetres() = assertEquals(listOf(AiCommand.ScaleBy(Axis.Y, 20.0)), p("2 cm länger"))
    @Test fun narrower() = assertEquals(listOf(AiCommand.ScaleBy(Axis.X, -5.0)), p("um 5 mm schmaler"))
    @Test fun rotateDefaultZ() = assertEquals(listOf(AiCommand.Rotate(Axis.Z, 90.0)), p("dreh es um 90 Grad"))
    @Test fun rotateX() = assertEquals(listOf(AiCommand.Rotate(Axis.X, 45.0)), p("drehe 45° um die x-achse"))
    @Test fun moveLeft() = assertEquals(listOf(AiCommand.Move(-10.0, 0.0, 0.0)), p("verschiebe 10 mm nach links"))
    @Test fun moveUp() = assertEquals(listOf(AiCommand.Move(0.0, 0.0, 5.0)), p("schieb es 5 mm nach oben"))
    @Test fun mirror() = assertEquals(listOf(AiCommand.Mirror(Axis.Y)), p("spiegel an y"))
    @Test fun center() = assertEquals(listOf(AiCommand.Center), p("zentrieren"))
    @Test fun orient() = assertEquals(listOf(AiCommand.AutoOrient), p("automatisch ausrichten"))
    @Test fun cube() = assertEquals(listOf(AiCommand.Box(20.0, 20.0, 20.0)), p("erstelle einen Würfel mit 20 mm"))
    @Test fun box() = assertEquals(listOf(AiCommand.Box(40.0, 20.0, 10.0)), p("Quader 40 x 20 x 10"))
    @Test fun cylinder() = assertEquals(listOf(AiCommand.Cylinder(15.0, 30.0)), p("Zylinder Durchmesser 15 mm, 30 mm hoch"))
    @Test fun sphere() = assertEquals(listOf(AiCommand.Sphere(25.0)), p("Kugel 25 mm"))
    @Test fun decimalHole() = assertEquals(listOf(AiCommand.Hole(3.5)), p("Loch Ø 3,5 mm"))
    @Test fun scalePercent() = assertEquals(listOf(AiCommand.ScalePercent(null, 150.0)), p("skaliere auf 150 Prozent"))
    @Test fun twoSteps() = assertEquals(
        listOf(AiCommand.ScaleTo(Axis.X, 50.0), AiCommand.Center),
        p("Breite 50 mm dann zentrieren"),
    )
    @Test fun vagueGoesToModel() = assertTrue(p("mach es ergonomischer").isEmpty())

    @Test fun dsl() = assertEquals(
        listOf(AiCommand.ScaleBy(Axis.X, 10.0), AiCommand.Rotate(Axis.Z, 45.0), AiCommand.Hole(4.0)),
        AiCommandDsl.parse("SCALE_BY X 10\nROTATE Z 45\n- HOLE 4\nNONE"),
    )

    @Test fun cutTop() = assertEquals(
        listOf(AiCommand.Cutout(10000.0, 10000.0, 5.0, AiCommand.Anchor.FULL, AiCommand.Anchor.FULL, AiCommand.Anchor.MAX)),
        p("schneide oben 5 mm ab"),
    )
    @Test fun cutAt() = assertEquals(listOf(AiCommand.CutAbove(20.0)), p("schneid bei 20 mm durch"))
    @Test fun corner() = assertEquals(
        listOf(AiCommand.Cutout(10.0, 10.0, 5.0, AiCommand.Anchor.MIN, AiCommand.Anchor.CENTER, AiCommand.Anchor.MIN)),
        p("schneide unten links eine Ecke 10 x 10 x 5 mm raus"),
    )
    @Test fun groove() = assertEquals(
        listOf(AiCommand.Cutout(10000.0, 3.0, 2.0, AiCommand.Anchor.FULL, AiCommand.Anchor.CENTER, AiCommand.Anchor.MAX)),
        p("mach eine Nut 3 mm breit, 2 mm tief quer über die Oberseite"),
    )
    @Test fun stretch() = assertEquals(listOf(AiCommand.StretchZ(30.0, 15.0)), p("strecke es um 15 mm bei 30 mm"))
    @Test fun openPrinter() = assertEquals(listOf(AiCommand.Open(AiCommand.Screen.PRINTER, null)), p("öffne die Druckereinstellungen"))
    @Test fun nozzle() = assertEquals(
        listOf(AiCommand.SetSetting(AiCommand.Profile.FILAMENT, "Düse (°C)", listOf("nozzle_temperature"), "245", null)),
        p("erhöh beim PETG die Düse auf 245 Grad"),
    )
    @Test fun brimOff() = assertEquals(
        listOf(AiCommand.SetSetting(AiCommand.Profile.PRINT, "Brim", listOf("brim_type"), "no_brim")),
        p("Brim aus"),
    )
    @Test fun wakeWord() = assertEquals("mach es höher", AiVoice.afterWakeWord("Hey Cadi, mach es höher"))
}
