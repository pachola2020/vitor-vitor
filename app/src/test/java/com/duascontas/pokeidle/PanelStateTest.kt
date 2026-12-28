package com.duascontas.pokeidle
import org.junit.Assert.*
import org.junit.Test
class PanelStateTest{
    private val state=PanelState(geometry=Geometry(0,40,400,600))
    @Test fun onlySelectedVisible(){
        for(i in 1..4){
            val s=state.select(i)
            assertEquals(listOf(i),(1..4).filter{s.visible(it)})
            assertEquals(listOf(i),(1..4).filter{s.canTouch(it)})
            for(j in 1..4) assertEquals(if(i==j)1f else 0f,s.alpha(j),0f)
        }
    }
    @Test fun collapseRestoresSameTabGeometryOpacity(){
        val x=state.select(4).cycleOpacity()
        val c=x.collapse()
        assertTrue((1..4).none{c.canTouch(it)})
        assertEquals(x,c.restore())
    }
    @Test fun opacityCycle(){assertEquals(50,state.cycleOpacity().opacity);assertEquals(25,state.cycleOpacity().cycleOpacity().opacity);assertEquals(100,state.cycleOpacity().cycleOpacity().cycleOpacity().opacity)}
    @Test fun huntOptional(){assertTrue(state.select(9).visible(9));assertFalse(state.select(9).visible(1));assertEquals(state,state.select(0))}
    @Test fun clampsAfterRotation(){assertEquals(Geometry(0,0,360,200),Geometry(-100,600,900,50).clamp(360,200,280,200))}
}
