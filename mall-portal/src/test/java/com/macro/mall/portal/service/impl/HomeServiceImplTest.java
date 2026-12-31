package com.macro.mall.portal.service.impl;

import com.macro.mall.mapper.SmsFlashPromotionMapper;
import com.macro.mall.mapper.SmsFlashPromotionSessionMapper;
import com.macro.mall.mapper.SmsHomeAdvertiseMapper;
import com.macro.mall.model.SmsFlashPromotion;
import com.macro.mall.model.SmsFlashPromotionSession;
import com.macro.mall.portal.dao.HomeDao;
import com.macro.mall.portal.domain.HomeFlashPromotion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.Time;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HomeServiceImplTest {
    @Mock private SmsHomeAdvertiseMapper advertiseMapper;
    @Mock private HomeDao homeDao;
    @Mock private SmsFlashPromotionMapper flashPromotionMapper;
    @Mock private SmsFlashPromotionSessionMapper promotionSessionMapper;
    @InjectMocks private HomeServiceImpl homeService;

    private final SmsFlashPromotionSession current = session("08:00:00", "09:00:00");
    private final SmsFlashPromotionSession next = session("10:00:00", "11:00:00");

    @BeforeEach
    void setUp() {
        when(flashPromotionMapper.selectByExample(any())).thenReturn(List.of(new SmsFlashPromotion()));
        when(promotionSessionMapper.selectByExample(any())).thenReturn(List.of(current)).thenReturn(List.of(next));
    }

    @Test
    void returnsCurrentAndNextSessionTimesOnThePromotionDay() {
        LocalDate before = LocalDate.now();
        HomeFlashPromotion promotion = homeService.content().getHomeFlashPromotion();

        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = promotion.getStartTime().toInstant().atZone(zone).toLocalDate();
        assertTrue(day.equals(before) || day.equals(LocalDate.now()), "Unexpected session date: " + day);
        assertEquals(Date.from(day.atTime(8, 0).atZone(zone).toInstant()), promotion.getStartTime());
        assertEquals(Date.from(day.atTime(9, 0).atZone(zone).toInstant()), promotion.getEndTime());
        assertEquals(Date.from(day.atTime(10, 0).atZone(zone).toInstant()), promotion.getNextStartTime());
        assertEquals(Date.from(day.atTime(11, 0).atZone(zone).toInstant()), promotion.getNextEndTime());
    }

    @Test
    void preservesMissingEndTimeAndDoesNotModifyTheStoredTime() {
        next.setEndTime(null);

        HomeFlashPromotion promotion = homeService.content().getHomeFlashPromotion();

        assertNull(promotion.getNextEndTime());
        assertEquals(Time.valueOf("08:00:00").getTime(), current.getStartTime().getTime());
        assertEquals(Time.valueOf("10:00:00").getTime(), next.getStartTime().getTime());
    }

    private SmsFlashPromotionSession session(String start, String end) {
        SmsFlashPromotionSession session = new SmsFlashPromotionSession();
        session.setStartTime(new Date(Time.valueOf(start).getTime()));
        session.setEndTime(new Date(Time.valueOf(end).getTime()));
        return session;
    }
}
