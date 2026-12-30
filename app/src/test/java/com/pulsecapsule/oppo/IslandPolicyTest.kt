package com.pulsecapsule.oppo

import com.pulsecapsule.oppo.engine.*
import org.junit.Assert.*
import org.junit.Test

class IslandPolicyTest {
    @Test fun callInterruptsCodeAndMusicThenRestoresBoth() {
        val all = IslandPolicy(call=true,code=true,message=true,music=true)
        assertEquals(Story.CALL,all.story)
        assertEquals(Story.CODE,all.copy(call=false).story)
        assertEquals(Story.MUSIC,all.copy(call=false,code=false,message=false).story)
    }
    @Test fun transientStoriesCannotPinTheWindow() {
        val notice = IslandPolicy(message=true,volume=true)
        assertFalse(notice.keepMini(0))
        assertTrue(notice.copy(music=true).keepMini(0))
        assertFalse(notice.copy(music=true).keepMini(1))
        assertFalse(notice.copy(music=true).keepMini(2))
        assertTrue(notice.copy(timer=true).keepMini(2))
    }
    @Test fun messagesAndChargingDoNotShareProgressWithMedia() {
        val both = IslandPolicy(music=true,timer=true)
        assertTrue(both.splitTimer)
        assertFalse(both.copy(message=true).splitTimer)
        assertEquals(Story.CHARGE,both.copy(charge=true).story)
        assertEquals(Story.MESSAGE,both.copy(message=true,live=true).story)
    }
    @Test fun neverClipTheBubbleOrLoseTheAnchor() {
        for (density in listOf(1f,1.5f,2f,2.75f,3.5f)) {
            for (width in listOf(320,600,720,1080,1600,2800)) {
                for (anchor in listOf(-560,0,width/2,width,4000)) {
                    for (modeWidth in listOf(76,140,192,224,304,356,424)) {
                        val b=IslandBounds.fit(width,density,anchor,modeWidth,true)
                        assertTrue(b.left>=0 && b.width>0 && b.left+b.width+b.bubble <= width)
                    }
                }
            }
        }
        assertEquals(360,IslandBounds.fit(720,2f,360,224,false).let { it.left+it.width/2 })
    }
}
