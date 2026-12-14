package com.qingyou.swpu.ui.schedule

import org.junit.Assert.assertEquals
import org.junit.Test

class RoomLabelTest {
    @Test fun keepsFullNameWhenItFits() {
        assertEquals("第四教学楼401", roomLabel("第四教学楼401") { true })
    }

    @Test fun keepsRoomTogetherOnNarrowScreens() {
        assertEquals("四教\n401", roomLabel("第四教学楼401") { it.lines().all { line -> line.length <= 3 } })
        assertEquals("四教A410", roomLabel("第四教学楼A410") { !it.contains('\n') && it.length <= 6 })
    }

    @Test fun prioritizesRoomAndLeavesOtherLocationsAlone() {
        assertEquals("4102", roomLabel("第四教学楼4102") { it.length <= 4 })
        assertEquals("青汉泽篮球场", roomLabel("青汉泽篮球场") { false })
    }
}
