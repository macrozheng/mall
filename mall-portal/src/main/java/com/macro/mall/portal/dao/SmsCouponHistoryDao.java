package com.macro.mall.portal.dao;

import com.macro.mall.model.SmsCoupon;
import com.macro.mall.portal.domain.SmsCouponHistoryDetail;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 会员优惠券领取记录管理自定义Dao
 * Created by macro on 2018/8/29.
 */
public interface SmsCouponHistoryDao {
    /**
     * 获取优惠券历史详情
     */
    List<SmsCouponHistoryDetail> getDetailList(@Param("memberId") Long memberId);

    /**
     * 获取指定会员优惠券列表
     */
    List<SmsCoupon> getCouponList(@Param("memberId") Long memberId, @Param("useStatus")Integer useStatus);

    /**      * 核销：把该会员某模板下"未使用"的一张券标记为已使用，并回填 order_id/order_sn      * 返回 1 表示核销成功；0 表示没有可用券（已被别处用掉/已过期）      */     int consumeByOrder(@Param("couponId") Long couponId, @Param("memberId") Long memberId,                        @Param("orderId") Long orderId, @Param("orderSn") String orderSn);      /**      * 回滚：按 order_id 精确把这张券恢复为未使用（关单/取消时使用）      * 返回 1 表示回滚成功；0 表示没有可回滚的记录（老数据 order_id 为空 / 已退过）      */     int refundByOrderId(@Param("orderId") Long orderId);
}
