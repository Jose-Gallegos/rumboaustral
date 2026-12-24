package cl.bovinoapp.rumboaustral.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {
    @Test
    fun areaDeUnCuadradoPequenoCoincideConLaAproximacionPlana() {
        // Cuadrado chico cerca del ecuador: a esta escala, curvatura despreciable, por lo que el
        // area geodesica debe acercarse a la aproximacion plana lado x lado.
        val sideDegrees = 0.001
        val metersPerDegree = 111_320.0
        val vertices = listOf(
            0.0 to 0.0,
            0.0 to sideDegrees,
            sideDegrees to sideDegrees,
            sideDegrees to 0.0
        )
        val expectedAreaSqMeters = (sideDegrees * metersPerDegree) * (sideDegrees * metersPerDegree)
        val actual = polygonAreaSqMeters(vertices)
        assertEquals(expectedAreaSqMeters, actual, expectedAreaSqMeters * 0.01)
    }

    @Test
    fun areaEsIndependienteDelSentidoDeRecorrido() {
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.001 to 0.001, 0.001 to 0.0)
        val reversed = vertices.reversed()
        assertEquals(polygonAreaSqMeters(vertices), polygonAreaSqMeters(reversed), 1e-6)
    }

    @Test
    fun perimetroDeUnCuadradoEsCuatroVecesElLado() {
        val sideDegrees = 0.001
        val vertices = listOf(
            0.0 to 0.0,
            0.0 to sideDegrees,
            sideDegrees to sideDegrees,
            sideDegrees to 0.0
        )
        val sideMeters = distanceMeters(0.0, 0.0, 0.0, sideDegrees)
        assertEquals(sideMeters * 4, polygonPerimeterMeters(vertices), 0.5)
    }

    @Test
    fun poligonoDegeneradoTieneSuperficieCercanaACero() {
        // Tres vertices colineales: no encierran superficie real.
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.0 to 0.002)
        assertEquals(0.0, polygonAreaSqMeters(vertices), 1e-6)
    }

    @Test
    fun areaRequiereAlMenosTresVertices() {
        try {
            polygonAreaSqMeters(listOf(0.0 to 0.0, 0.0 to 0.001))
            assertTrue("deberia haber lanzado IllegalArgumentException", false)
        } catch (e: IllegalArgumentException) {
            // esperado
        }
    }

    @Test
    fun triangulosRectangulosSimplesNoTienenAutointerseccion() {
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.001 to 0.0)
        assertFalse(polygonHasSelfIntersection(vertices))
    }

    @Test
    fun cuadradoSimpleNoTieneAutointerseccion() {
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.001 to 0.001, 0.001 to 0.0)
        assertFalse(polygonHasSelfIntersection(vertices))
    }

    @Test
    fun cuadrilateroEnFormaDeMoñoTieneAutointerseccion() {
        // Vertices en orden "cruzado" (0,0)-(1,1) y (0,1)-(1,0): los dos lados opuestos se cruzan
        // en el medio, como un moño/bowtie.
        val vertices = listOf(0.0 to 0.0, 0.001 to 0.001, 0.0 to 0.001, 0.001 to 0.0)
        assertTrue(polygonHasSelfIntersection(vertices))
    }

    @Test
    fun hectareasEsElAreaEnMetrosCuadradosDivididaEnDiezMil() {
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.001 to 0.001, 0.001 to 0.0)
        assertEquals(polygonAreaSqMeters(vertices) / 10_000.0, polygonAreaHectares(vertices), 1e-9)
    }

    @Test
    fun poligonoRealA53SurEsValidoYTieneSuperficiePositiva() {
        // Un cuadrilatero chico en Magallanes (-53°S), la latitud donde operan las estancias reales.
        val vertices = listOf(
            -53.000 to -70.500,
            -53.000 to -70.499,
            -53.001 to -70.499,
            -53.001 to -70.500
        )
        assertTrue(isValidPolygon(vertices))
        assertTrue(polygonAreaSqMeters(vertices) > 0.0)
    }

    @Test
    fun verticesColinealesEnDiagonalA53SurSonInvalidosAunqueElAreaCalculadaNoSeaExactamenteCero() {
        // Caso real detectado en revision: tres vertices "colineales" en grados lat/lon no son
        // exactamente colineales sobre la esfera a latitudes altas, asi que polygonAreaSqMeters
        // puede devolver una superficie chica pero no nula. La validacion de degenerados no debe
        // depender de esa superficie: debe rechazar el poligono igual, por colinealidad planar.
        val vertices = listOf(
            -53.00 to -70.00,
            -53.01 to -70.01,
            -53.02 to -70.02
        )
        assertFalse(isValidPolygon(vertices))
        assertTrue(polygonVerticesAreCollinear(vertices))
    }

    @Test
    fun verticesRepetidosSonInvalidos() {
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.0 to 0.001, 0.001 to 0.0)
        assertTrue(polygonHasDuplicateVertices(vertices))
        assertFalse(isValidPolygon(vertices))
    }

    @Test
    fun verticesRepetidosPorElCierreImplicitoSonInvalidos() {
        // El primer y el ultimo vertice son "vecinos" por el cierre implicito del anillo: si
        // coinciden, es el mismo caso de vertices repetidos, no un anillo cerrado valido.
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.001 to 0.0005, 0.0 to 0.0)
        assertTrue(polygonHasDuplicateVertices(vertices))
        assertFalse(isValidPolygon(vertices))
    }

    @Test
    fun trianguloSimpleEsValido() {
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.001, 0.001 to 0.0)
        assertTrue(isValidPolygon(vertices))
    }

    @Test
    fun poligonoConcavoCalculaLaSuperficieCorrecta() {
        // Hexagono en forma de "L": cuadrado de 2s x 2s al que se le quita una esquina de s x s,
        // superficie esperada (formula planar, valida cerca del ecuador) = 3 * s_metros^2.
        val s = 0.001
        val metersPerDegree = 111_320.0
        val sMeters = s * metersPerDegree
        val vertices = listOf(
            0.0 to 0.0,
            2 * s to 0.0,
            2 * s to s,
            s to s,
            s to 2 * s,
            0.0 to 2 * s
        )
        val expectedAreaSqMeters = 3 * sMeters * sMeters
        assertEquals(expectedAreaSqMeters, polygonAreaSqMeters(vertices), expectedAreaSqMeters * 0.01)
        assertFalse(polygonHasSelfIntersection(vertices))
        assertTrue(isValidPolygon(vertices))
    }

    @Test
    fun segmentosColinealesSolapadosSeDetectanComoAutointerseccion() {
        // Dos lados no adyacentes, ambos sobre la misma longitud (colineales) y cuyo rango de
        // latitud se superpone: deben detectarse como interseccion aunque no se crucen "en punta".
        val vertices = listOf(0.0 to 0.0, 0.003 to 0.0, 0.001 to 0.0, 0.002 to 0.0)
        assertTrue(polygonHasSelfIntersection(vertices))
    }

    @Test
    fun autointerseccionQueInvolucraElLadoDeCierreSeDetecta() {
        // Las dos diagonales de un cuadrado: el lado de cierre (ultimo vertice -> primero) cruza
        // el lado opuesto no adyacente, no uno de los lados "normales".
        val vertices = listOf(0.0 to 0.0, 0.0 to 0.002, 0.002 to 0.0, 0.002 to 0.002)
        assertTrue(polygonHasSelfIntersection(vertices))
    }

    @Test
    fun cuadrilateroEnFormaDeMoñoEsInvalidoAunqueNoTengaVerticesRepetidosNiColineales() {
        val vertices = listOf(0.0 to 0.0, 0.001 to 0.001, 0.0 to 0.001, 0.001 to 0.0)
        assertFalse(polygonHasDuplicateVertices(vertices))
        assertFalse(polygonVerticesAreCollinear(vertices))
        assertFalse(isValidPolygon(vertices))
    }

    @Test
    fun coordenadasInvalidasSonInvalidas() {
        val fueraDeRango = listOf(0.0 to 0.0, 0.0 to 0.001, 95.0 to 0.0005)
        assertFalse(isValidPolygon(fueraDeRango))

        val longitudFueraDeRango = listOf(0.0 to 0.0, 0.0 to 0.001, 0.001 to 200.0)
        assertFalse(isValidPolygon(longitudFueraDeRango))

        val conNaN = listOf(0.0 to 0.0, 0.0 to 0.001, Double.NaN to 0.0005)
        assertFalse(isValidPolygon(conNaN))

        val conInfinito = listOf(0.0 to 0.0, 0.0 to 0.001, Double.POSITIVE_INFINITY to 0.0005)
        assertFalse(isValidPolygon(conInfinito))
    }

    @Test
    fun listasVaciasOCortasSonInvalidasYNoLanzanExcepcion() {
        assertFalse(isValidPolygon(emptyList()))
        assertFalse(polygonHasDuplicateVertices(emptyList()))
        assertTrue(polygonVerticesAreCollinear(emptyList()))
        assertFalse(polygonHasSelfIntersection(emptyList()))

        val unSoloVertice = listOf(0.0 to 0.0)
        assertFalse(isValidPolygon(unSoloVertice))
        assertFalse(polygonHasDuplicateVertices(unSoloVertice))
        assertTrue(polygonVerticesAreCollinear(unSoloVertice))
        assertFalse(polygonHasSelfIntersection(unSoloVertice))

        val dosVertices = listOf(0.0 to 0.0, 0.0 to 0.001)
        assertFalse(isValidPolygon(dosVertices))
    }

    @Test
    fun poligonoQueCruzaElAntimeridianoCalculaSuperficiePositivaRazonable() {
        // Cuadrado chico centrado justo en el antimeridiano (179.9995 a -179.9995, el mismo
        // "ancho" de 0.001 grados que el resto de los tests de area).
        val sideDegrees = 0.001
        val metersPerDegree = 111_320.0
        val vertices = listOf(
            0.0 to 179.9995,
            0.0 to -179.9995,
            sideDegrees to -179.9995,
            sideDegrees to 179.9995
        )
        val expectedAreaSqMeters = (sideDegrees * metersPerDegree) * (sideDegrees * metersPerDegree)
        val actual = polygonAreaSqMeters(vertices)
        assertEquals(expectedAreaSqMeters, actual, expectedAreaSqMeters * 0.01)
        assertTrue(isValidPolygon(vertices))
        assertFalse(polygonHasSelfIntersection(vertices))
    }
}
