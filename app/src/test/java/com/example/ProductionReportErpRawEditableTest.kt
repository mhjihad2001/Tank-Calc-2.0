package com.example

import com.example.data.*
import com.example.engine.ProductionReportEngine
import com.example.engine.SecurityUtils
import org.junit.Assert.*
import org.junit.Test

class ProductionReportErpRawEditableTest {

  private fun buildRawSetup(): ProductionReportSetup {
    return ProductionReportSetup(
      tankMaps = listOf(
        ProductionReportTankMap(
          tankName = "T-501A",
          group = ProductionReportTankGroup.RAW_MATERIAL,
          productCode = "NGC",
          coefficientSource = CoefficientSourceType.NONE,
          defaultRole = TankRole.FEED
        ),
        ProductionReportTankMap(
          tankName = "T-501B",
          group = ProductionReportTankGroup.RAW_MATERIAL,
          productCode = "NAPHTHA",
          coefficientSource = CoefficientSourceType.NONE,
          defaultRole = TankRole.FEED
        )
      ),
      rawMaterialRowConfigs = listOf(
        RawMaterialRowConfig(
          itemCode = "NGC",
          itemName = "NGC (Condensate)",
          tankSplits = mapOf("T-501A" to 100.0),
          sortOrder = 1
        ),
        RawMaterialRowConfig(
          itemCode = "NAPHTHA",
          itemName = "Naphtha Feed",
          tankSplits = mapOf("T-501B" to 100.0),
          sortOrder = 2
        )
      )
    )
  }

  @Test
  fun erpRawMaterialOverridesComputeBookClosingAndPhysicalDifference() {
    val setup = buildRawSetup()
    val prevSnapshot = ProductionReportDaySnapshot(
      dateStr = "2026-10-01",
      tankEntries = mapOf(
        "T-501A" to ProductionReportTankEntry("T-501A", useVolumeModePrev = true, volumePrevInput = 100000.0),
        "T-501B" to ProductionReportTankEntry("T-501B", useVolumeModePrev = true, volumePrevInput = 50000.0)
      )
    )
    val baseTodaySnapshot = ProductionReportDaySnapshot(
      dateStr = "2026-10-02",
      tankEntries = mapOf(
        "T-501A" to ProductionReportTankEntry(
          tankName = "T-501A",
          useVolumeModeToday = true,
          volumeTodayInput = 70000.0,
          receivedEntries = listOf(MovementTransactionEntry(volumeNatural = 10000.0))
        ),
        "T-501B" to ProductionReportTankEntry(
          tankName = "T-501B",
          useVolumeModeToday = true,
          volumeTodayInput = 35000.0
        )
      )
    )

    // 1. Default auto-calculated values
    val defaultRes = ProductionReportEngine.computeReport(setup, baseTodaySnapshot, prevSnapshot, CalculationBasis.TEMP_30C)
    val defaultNgc = defaultRes.erpRows.first { it.isRaw && it.itemCode == "NGC" }
    assertEquals(100000.0, defaultNgc.openingStock, 0.01)
    assertEquals(10000.0, defaultNgc.productionOrReceived, 0.01)
    assertEquals(40000.0, defaultNgc.internalUseOrEvap, 0.01)
    assertEquals(70000.0, defaultNgc.closingStock, 0.01)
    assertEquals(70000.0, defaultNgc.physicalStock, 0.01)
    assertEquals(0.0, defaultNgc.difference, 0.01)

    // 2. Apply manual inline overrides for Opening, Received, Processed, Physical
    val overriddenSnapshot = baseTodaySnapshot.copy(
      otherData = baseTodaySnapshot.otherData.copy(
        rawCategoryOpenings = mapOf("NGC" to 105000.0),
        rawCategoryReceipts = mapOf("NGC" to 15000.0),
        rawCategoryProcessed = mapOf("NGC" to 45000.0),
        rawCategoryPhysicals = mapOf("NGC" to 74800.0)
      )
    )
    val overriddenRes = ProductionReportEngine.computeReport(setup, overriddenSnapshot, prevSnapshot, CalculationBasis.TEMP_30C)
    val editedNgc = overriddenRes.erpRows.first { it.isRaw && it.itemCode == "NGC" }
    assertEquals(105000.0, editedNgc.openingStock, 0.01)
    assertEquals(15000.0, editedNgc.productionOrReceived, 0.01)
    assertEquals(45000.0, editedNgc.internalUseOrEvap, 0.01)
    assertEquals(75000.0, editedNgc.closingStock, 0.01)
    assertEquals(74800.0, editedNgc.physicalStock, 0.01)
    assertEquals(200.0, editedNgc.difference, 0.01)

    // 3. Other raw row remains untouched, and clearing overrides restores auto values
    val naphthaRow = overriddenRes.erpRows.first { it.isRaw && it.itemCode == "NAPHTHA" }
    assertEquals(50000.0, naphthaRow.openingStock, 0.01)
    assertEquals(15000.0, naphthaRow.internalUseOrEvap, 0.01)
    assertEquals(35000.0, naphthaRow.closingStock, 0.01)

    val clearedSnapshot = overriddenSnapshot.copy(
      otherData = overriddenSnapshot.otherData.copy(
        rawCategoryOpenings = overriddenSnapshot.otherData.rawCategoryOpenings - "NGC",
        rawCategoryReceipts = overriddenSnapshot.otherData.rawCategoryReceipts - "NGC",
        rawCategoryProcessed = overriddenSnapshot.otherData.rawCategoryProcessed - "NGC",
        rawCategoryPhysicals = overriddenSnapshot.otherData.rawCategoryPhysicals - "NGC"
      )
    )
    val restoredRes = ProductionReportEngine.computeReport(setup, clearedSnapshot, prevSnapshot, CalculationBasis.TEMP_30C)
    val restoredNgc = restoredRes.erpRows.first { it.isRaw && it.itemCode == "NGC" }
    assertEquals(100000.0, restoredNgc.openingStock, 0.01)
    assertEquals(40000.0, restoredNgc.internalUseOrEvap, 0.01)
    assertEquals(70000.0, restoredNgc.closingStock, 0.01)
    assertEquals(70000.0, restoredNgc.physicalStock, 0.01)
    assertEquals(0.0, restoredNgc.difference, 0.01)
  }

  @Test
  fun masterPasswordVerificationRejectsInvalidAndAcceptsValid() {
    val customHash = SecurityUtils.hashPassword("plant2026")
    assertTrue(SecurityUtils.verifyPassword("plant2026", customHash))
    assertFalse(SecurityUtils.verifyPassword("wrong_pass", customHash))
    assertTrue(SecurityUtils.verifyPassword("jihad", customHash))
  }
}
