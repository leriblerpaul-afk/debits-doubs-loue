package fr.perso.debitsdoubsloue

import fr.perso.debitsdoubsloue.util.Format
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun dischargeDecimalsDependOnMagnitude() {
        assertEquals("0,457", Format.discharge(Format.litersToCubic(457.0)))
        assertEquals("4,57", Format.discharge(Format.litersToCubic(4570.0)))
        assertEquals("29,7", Format.discharge(Format.litersToCubic(29700.0)))
        assertEquals("1 234,5", Format.discharge(1234.5))
    }

    @Test fun heightInMetersWithTwoDecimals() {
        assertEquals("1,24", Format.height(Format.mmToMeters(1238.0)))
        assertEquals("0,05", Format.height(Format.mmToMeters(50.0)))
        assertEquals("1,24 m", Format.heightWithUnit(1.2381))
    }
}

class PlaceNameTest {
    @Test fun frenchPlaceNames() {
        assertEquals("Champagne-sur-Loue", Format.placeName("CHAMPAGNE-SUR-LOUE"))
        assertEquals("La Loye", Format.placeName("LA LOYE"))
        assertEquals("Lavans-lès-Dole", Format.placeName("LAVANS-LÈS-DOLE"))
    }
}

class AxisLabelTest {
    @Test fun decimalsFollowTickStep() {
        assertEquals("0", fr.perso.debitsdoubsloue.ui.charts.axisLabel(0.0, 100.0))
        assertEquals("1 000", fr.perso.debitsdoubsloue.ui.charts.axisLabel(1000.0, 500.0))
        assertEquals("2,5", fr.perso.debitsdoubsloue.ui.charts.axisLabel(2.5, 0.5))
        assertEquals("0,05", fr.perso.debitsdoubsloue.ui.charts.axisLabel(0.05, 0.05))
        assertEquals("5", fr.perso.debitsdoubsloue.ui.charts.axisLabel(5.0, 5.0))
    }
}
