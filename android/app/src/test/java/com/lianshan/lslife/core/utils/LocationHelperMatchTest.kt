package com.qingyuan.lslife.core.utils

import com.qingyuan.lslife.core.data.AddressNode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class LocationHelperMatchTest {

    companion object {
        private lateinit var addressNodes: List<AddressNode>

        @JvmStatic
        @BeforeClass
        fun setUpClass() {
            val candidates = listOf(
                File("src/main/assets/pcas.json"),
                File("app/src/main/assets/pcas.json")
            )
            val file = candidates.firstOrNull { it.exists() }
                ?: error("pcas.json not found in ${candidates.map { it.absolutePath }}")
            val json = Json { ignoreUnknownKeys = true }
            addressNodes = json.decodeFromString(file.readText(Charsets.UTF_8))
        }
    }

    @Test
    fun matchQingyuanFullFourLevels() {
        val result = LocationHelper.matchRegionInTree(
            addressNodes = addressNodes,
            adminArea = "广东省",
            locality = "清远市",
            subLocality = "清城区",
            thoroughfare = "先锋西路",
            featureName = "18号",
            fullAddress = "中国广东省清远市清城区凤城街道先锋西路18号"
        )
        assertNotNull(result)
        assertEquals("广东省-清远市-清城区-凤城街道", result!!.fullRegion)
        assertEquals("凤城街道", result.displayTown)
        assertEquals("广东省", result.province?.name)
        assertEquals("清远市", result.city?.name)
        assertEquals("清城区", result.county?.name)
        assertEquals("凤城街道", result.town?.name)
    }

    @Test
    fun matchLianshanAutonomousCountyShortName() {
        val result = LocationHelper.matchRegionInTree(
            addressNodes = addressNodes,
            adminArea = "广东省",
            locality = "清远市",
            subLocality = "连山县",
            thoroughfare = null,
            featureName = null,
            fullAddress = "中国广东省清远市连山壮族瑶族自治县吉田镇金山路1号"
        )
        assertNotNull(result)
        assertEquals("广东省-清远市-连山壮族瑶族自治县-吉田镇", result!!.fullRegion)
        assertEquals("连山壮族瑶族自治县", result.county?.name)
        assertEquals("吉田镇", result.town?.name)
    }

    @Test
    fun matchBeijingMunicipality() {
        val result = LocationHelper.matchRegionInTree(
            addressNodes = addressNodes,
            adminArea = "北京市",
            locality = "北京市",
            subLocality = "东城区",
            thoroughfare = "王府井大街",
            featureName = null,
            fullAddress = "中国北京市东城区东华门街道王府井大街"
        )
        assertNotNull(result)
        assertEquals("北京市-市辖区-东城区-东华门街道", result!!.fullRegion)
        assertEquals("市辖区", result.city?.name)
        assertEquals("东城区", result.county?.name)
        assertEquals("东华门街道", result.town?.name)
    }

    @Test
    fun matchChongqingMultiLevel2Branches() {
        val result = LocationHelper.matchRegionInTree(
            addressNodes = addressNodes,
            adminArea = "重庆市",
            locality = "重庆市",
            subLocality = "渝中区",
            thoroughfare = null,
            featureName = null,
            fullAddress = "中国重庆市渝中区解放碑"
        )
        assertNotNull(result)
        assertEquals("重庆市", result!!.province?.name)
        assertEquals("市辖区", result.city?.name)
        assertEquals("渝中区", result.county?.name)
    }

    @Test
    fun matchThreeLevelsWithoutFabricatingTown() {
        val result = LocationHelper.matchRegionInTree(
            addressNodes = addressNodes,
            adminArea = "广东省",
            locality = "清远市",
            subLocality = "清城区",
            thoroughfare = null,
            featureName = null,
            fullAddress = "中国广东省清远市清城区"
        )
        assertNotNull(result)
        assertEquals("广东省-清远市-清城区", result!!.fullRegion)
        assertNull(result.town)
        assertEquals("清城区", result.displayTown)
    }

    @Test
    fun findNodesByRegionStringAndDefaultQingyuan() {
        val defaultQy = LocationHelper.defaultQingyuanNodes(addressNodes)
        assertEquals("广东省", defaultQy.province?.name)
        assertEquals("清远市", defaultQy.city?.name)
        assertEquals("清城区", defaultQy.county?.name)
        assertEquals("凤城街道", defaultQy.town?.name)

        val parsed = LocationHelper.findNodesByRegionString(
            addressNodes,
            "广东省-清远市-英德市-英城街道"
        )
        assertEquals("广东省", parsed.province?.name)
        assertEquals("清远市", parsed.city?.name)
        assertEquals("英德市", parsed.county?.name)
        assertEquals("英城街道", parsed.town?.name)
    }
}
