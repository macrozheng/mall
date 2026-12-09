package com.macro.mall.dao;

import com.macro.mall.dto.OmsOrderDeliveryParam;
import com.macro.mall.dto.OmsOrderDetail;
import com.macro.mall.dto.OmsOrderQueryParam;
import com.macro.mall.model.OmsOrder;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 订单查询自定义Dao
 * Created by macro on 2018/10/12.
 */
public interface OmsOrderDao {
    /**
     * 条件查询订单
     */
    List<OmsOrder> getList(@Param("queryParam") OmsOrderQueryParam queryParam);

    /**
     * 批量发货
     */
    int delivery(@Param("list") List<OmsOrderDeliveryParam> deliveryParamList);

    /**
     * 获取订单详情
     */
    OmsOrderDetail getDetail(@Param("id") Long id);

    /**
     * 关闭允许关闭的订单
     */
    int closeIfClosable(@Param("id") Long id);

    /**
     * 释放锁定库存
     */
    int releaseSkuStockLock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    /**
     * 增加积分
     */
    int addIntegration(@Param("id") Long id, @Param("delta") Integer delta);

    /**
     * 按 order_id 精确回滚优惠券（恢复为未使用，清空 use_time）
     */
    int refundCouponByOrderId(@Param("orderId") Long orderId);

    /**
     * 优惠券已使用数量 -1（防负数）
     */
    int decrementCouponUseCount(@Param("couponId") Long couponId);
}
