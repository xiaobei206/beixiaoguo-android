package com.beixiaoguo.player
import org.junit.Assert.assertEquals
import org.junit.Test
class RamBudgetTest{
 private val m=1024L*1024L;private val g=1024L*m
 @Test fun oldDevicesAreCapped(){assertEquals(384*m,computeEffectiveRamBudgetBytes(8192*m,4*g,3*g,true));assertEquals(384*m,computeEffectiveRamBudgetBytes(8192*m,6*g,4*g,true))}
 @Test fun flagshipDevicesScale(){assertEquals(4*g,computeEffectiveRamBudgetBytes(8192*m,16*g,12*g,true));assertEquals(6*g,computeEffectiveRamBudgetBytes(8192*m,24*g,16*g,true));assertEquals(2*g,computeEffectiveRamBudgetBytes(4096*m,16*g,4*g,true))}
 @Test fun disabledReturnsZero(){assertEquals(0,computeEffectiveRamBudgetBytes(512*m,8*g,6*g,false))}
}