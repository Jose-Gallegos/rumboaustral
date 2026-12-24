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

    @Test
    fun overlapAreaEsCeroSinExclusiones() {
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.02)
        assertEquals(0.0, overlapAreaSqMeters(paddock, emptyList()), 1e-6)
    }

    @Test
    fun overlapAreaEsCeroCuandoLaExclusionNoTocaElPotrero() {
        // Exclusion lejos del potrero: ni siquiera pasa el prefiltro de rectangulo envolvente.
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.02)
        val exclusion = squareRing(lat0 = -54.0, lon0 = -71.5, sideDegrees = 0.02)
        assertEquals(0.0, overlapAreaSqMeters(paddock, listOf(exclusion)), 1e-6)
    }

    @Test
    fun overlapAreaDeUnaExclusionTotalmenteDentroDelPotreroEsSuSuperficie() {
        // Caso "Campo Minado": una zona de exclusion chica, enteramente dentro del potrero.
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.02)
        val exclusion = squareRing(lat0 = -52.99, lon0 = -70.49, sideDegrees = 0.005)
        val expected = polygonAreaSqMeters(exclusion)
        val actual = overlapAreaSqMeters(paddock, listOf(exclusion))
        assertEquals(expected, actual, expected * 0.01)
    }

    @Test
    fun overlapAreaDeUnaExclusionQueSoloCruzaUnBordeEsLaMitadAproximada() {
        // Cuadrado de exclusion centrado justo en el borde este del potrero: la mitad queda adentro.
        val sideDegrees = 0.02
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = sideDegrees)
        val exclusionSide = 0.01
        val exclusion = squareRing(
            lat0 = -53.0 + sideDegrees / 2 - exclusionSide / 2,
            lon0 = -70.5 + sideDegrees - exclusionSide / 2,
            sideDegrees = exclusionSide
        )
        val expected = polygonAreaSqMeters(exclusion) / 2.0
        val actual = overlapAreaSqMeters(paddock, listOf(exclusion))
        assertEquals(expected, actual, expected * 0.02)
    }

    @Test
    fun overlapAreaDeDosExclusionesSuperpuestasEntreSiNoSeRestaDosVeces() {
        // Dos exclusiones que se superponen entre si (como "Campo Minado 1" y "2" en los datos
        // reales inspeccionados): la union, no la suma, es lo que se resta del potrero. Ambas
        // caen enteras dentro del potrero, asi que el valor esperado se puede calcular aparte por
        // inclusion-exclusion: area(A) + area(B) - area(A ∩ B), con A ∩ B el rectangulo donde se
        // superponen (ambos cuadrados son axis-aligned, asi que esa interseccion es facil de
        // obtener a mano, independiente del codigo bajo prueba).
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.02)
        val exclusionA = squareRing(lat0 = -52.995, lon0 = -70.495, sideDegrees = 0.006)
        val exclusionB = squareRing(lat0 = -52.995, lon0 = -70.492, sideDegrees = 0.006)
        // lonA: [-70.495, -70.489], lonB: [-70.492, -70.486] -> se superponen en [-70.492, -70.489]
        // (ancho 0.003); la latitud es la misma en A y B (mismo lat0 y lado), asi que el alto de
        // la interseccion es el lado completo, 0.006, no 0.003.
        val intersectionAB = rectRing(lat0 = -52.995, lon0 = -70.492, latSideDegrees = 0.006, lonSideDegrees = 0.003)

        val expectedUnion = polygonAreaSqMeters(exclusionA) + polygonAreaSqMeters(exclusionB) -
            polygonAreaSqMeters(intersectionAB)
        val overlapOfTwo = overlapAreaSqMeters(paddock, listOf(exclusionA, exclusionB))
        assertEquals(expectedUnion, overlapOfTwo, expectedUnion * 0.01)

        val sumOfBoth = overlapAreaSqMeters(paddock, listOf(exclusionA)) +
            overlapAreaSqMeters(paddock, listOf(exclusionB))
        assertTrue("la union debe ser menor que la suma de ambas por separado (se superponen)", overlapOfTwo < sumOfBoth)
    }

    @Test
    fun overlapAreaCubreTodoElPotreroCuandoLaExclusionLoContiene() {
        // Cobertura total: la exclusion es mas grande que el potrero y lo contiene entero.
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.02)
        val exclusion = squareRing(lat0 = -53.001, lon0 = -70.501, sideDegrees = 0.022)
        val expected = polygonAreaSqMeters(paddock)
        val actual = overlapAreaSqMeters(paddock, listOf(exclusion))
        assertEquals(expected, actual, expected * 0.01)
    }

    @Test
    fun overlapAreaEnUnPotreroConcavoSoloCuentaLaParteQueCaeDentroDeLaL() {
        // Potrero en forma de "L" (como el de poligonoConcavoCalculaLaSuperficieCorrecta): la
        // exclusion cae justo en la esquina que la L no cubre, asi que solo una parte de la
        // exclusion debe contar como solapamiento.
        val s = 0.01
        val paddock = listOf(
            0.0 to 0.0,
            2 * s to 0.0,
            2 * s to s,
            s to s,
            s to 2 * s,
            0.0 to 2 * s
        )
        // Cuadrado de lado s centrado en (s, s) -esquina que la L no cubre-, asi que ocupa
        // [0.5s, 1.5s] en ambos ejes. La porcion que cae dentro del hueco de la L (el cuadrado
        // [s, 2s] x [s, 2s]) es el cuadrado [s, 1.5s] x [s, 1.5s], de lado 0.5s: un cuarto del
        // area de la exclusion (0.25 s² de 1 s²). Por lo tanto, el 75% restante de la exclusion
        // cae dentro de la L y debe contarse como solapamiento.
        val exclusionSide = s
        val exclusion = squareRing(lat0 = s - exclusionSide / 2, lon0 = s - exclusionSide / 2, sideDegrees = exclusionSide)
        val expected = polygonAreaSqMeters(exclusion) * 0.75
        val actual = overlapAreaSqMeters(paddock, listOf(exclusion))
        assertEquals(expected, actual, expected * 0.01)
    }

    @Test
    fun overlapAreaSumaDosExclusionesDisjuntasComoUnMultipoligono() {
        // Dos exclusiones separadas entre si, cada una dentro del potrero: la union (e
        // interseccion con el potrero) es un MultiPolygon de dos partes, no un solo Polygon.
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.02)
        val exclusionA = squareRing(lat0 = -52.995, lon0 = -70.495, sideDegrees = 0.003)
        val exclusionB = squareRing(lat0 = -52.985, lon0 = -70.485, sideDegrees = 0.003)
        val expected = polygonAreaSqMeters(exclusionA) + polygonAreaSqMeters(exclusionB)
        val actual = overlapAreaSqMeters(paddock, listOf(exclusionA, exclusionB))
        assertEquals(expected, actual, expected * 0.01)
    }

    @Test
    fun overlapAreaDeUnMarcoConHuecoDescuentaSoloElAreaDelMarco() {
        // Cuatro exclusiones en forma de "marco" (como un picture frame) alrededor de un hueco
        // central: al unirse forman un solo poligono con un anillo interior (hueco). El
        // solapamiento esperado es el area externa del marco menos la del hueco, nunca el area
        // externa completa (eso pasaria si jtsPolygonAreaSqMeters no restara el hueco).
        val outerSide = 0.012
        val innerSide = 0.006
        val lat0 = -53.0
        val lon0 = -70.5
        val barThickness = (outerSide - innerSide) / 2.0
        val outer = squareRing(lat0, lon0, outerSide)
        val paddock = squareRing(lat0 - 0.001, lon0 - 0.001, outerSide + 0.002)

        val bottom = rectRing(lat0, lon0, barThickness, outerSide)
        val top = rectRing(lat0 + barThickness + innerSide, lon0, barThickness, outerSide)
        val left = rectRing(lat0 + barThickness, lon0, innerSide, barThickness)
        val right = rectRing(lat0 + barThickness, lon0 + barThickness + innerSide, innerSide, barThickness)
        val innerHole = rectRing(lat0 + barThickness, lon0 + barThickness, innerSide, innerSide)

        val expected = polygonAreaSqMeters(outer) - polygonAreaSqMeters(innerHole)
        val actual = overlapAreaSqMeters(paddock, listOf(top, bottom, left, right))
        assertEquals(expected, actual, expected * 0.02)
    }

    @Test
    fun overlapAreaFuncionaCuandoElPotreroCruzaElAntimeridiano() {
        // El prefiltro de rectangulo envolvente usa diferencias de longitud
        // (shortestLongitudeDeltaDegrees), no longitudes crudas: un potrero que cruza ±180° no
        // debe terminar con un rectangulo que "cubre" casi todo el planeta (lo que aceptaria
        // cualquier exclusion por error) ni, al reves, rechazar una exclusion que de verdad se
        // superpone cerca de la linea.
        val paddock = listOf(
            0.0 to 179.9995,
            0.0 to -179.9995,
            0.0005 to -179.9995,
            0.0005 to 179.9995
        )
        val exclusionCercaDeLaLinea = listOf(
            0.0001 to 179.9997,
            0.0001 to -179.9997,
            0.0003 to -179.9997,
            0.0003 to 179.9997
        )
        val expected = polygonAreaSqMeters(exclusionCercaDeLaLinea)
        val actual = overlapAreaSqMeters(paddock, listOf(exclusionCercaDeLaLinea))
        assertEquals(expected, actual, expected * 0.02)

        // Una exclusion lejos (en longitud cruda, del otro lado del mundo) no debe contarse como
        // solapamiento solo porque el bbox mal calculado del potrero "cruzado" cubriera cualquier
        // longitud.
        val exclusionLejana = squareRing(lat0 = 0.0, lon0 = 0.0, sideDegrees = 0.0005)
        assertEquals(0.0, overlapAreaSqMeters(paddock, listOf(exclusionLejana)), 1e-6)
    }

    @Test
    fun overlapAreaIgnoraUnaTangenciaPorDebajoDelUmbral() {
        // Exclusion que solo toca el borde del potrero por fuera: el area de interseccion es ~0,
        // debe quedar por debajo de MIN_OVERLAP_AREA_SQ_METERS y reportarse como 0.
        val sideDegrees = 0.02
        val paddock = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = sideDegrees)
        val exclusion = squareRing(lat0 = -53.0 + sideDegrees, lon0 = -70.5, sideDegrees = 0.01)
        assertEquals(0.0, overlapAreaSqMeters(paddock, listOf(exclusion)), 1e-6)
    }

    @Test
    fun ringsEquivalentIgnoraSentidoYVerticeInicial() {
        val square = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.01)
        val reversed = square.reversed()
        val rotated = square.drop(2) + square.take(2)
        assertTrue(ringsEquivalent(square, reversed))
        assertTrue(ringsEquivalent(square, rotated))
        assertTrue(ringsEquivalent(square, reversed.drop(1) + reversed.take(1)))
    }

    @Test
    fun ringsEquivalentIgnoraElVerticeDeCierreRepetido() {
        val square = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.01)
        val closed = square + square.first()
        assertTrue(ringsEquivalent(square, closed))
    }

    @Test
    fun ringsEquivalentDistinguePoligonosDistintos() {
        val square = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.01)
        val movido = squareRing(lat0 = -53.1, lon0 = -70.5, sideDegrees = 0.01)
        assertFalse(ringsEquivalent(square, movido))
    }

    @Test
    fun ringsEquivalentToleraUnPequenoJitter() {
        val square = squareRing(lat0 = -53.0, lon0 = -70.5, sideDegrees = 0.01)
        // ~0.5 m de corrimiento en longitud: dentro de una tolerancia tipica de redigitalizacion.
        val jitter = square.map { (lat, lon) -> lat to lon + 0.0000045 }
        assertTrue(ringsEquivalent(square, jitter, toleranceMeters = 2.0))
    }

    private fun squareRing(lat0: Double, lon0: Double, sideDegrees: Double): List<Pair<Double, Double>> =
        rectRing(lat0, lon0, sideDegrees, sideDegrees)

    private fun rectRing(lat0: Double, lon0: Double, latSideDegrees: Double, lonSideDegrees: Double): List<Pair<Double, Double>> = listOf(
        lat0 to lon0,
        lat0 to lon0 + lonSideDegrees,
        lat0 + latSideDegrees to lon0 + lonSideDegrees,
        lat0 + latSideDegrees to lon0
    )
}
