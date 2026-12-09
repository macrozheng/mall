package com.macro.mall.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import com.github.pagehelper.PageHelper;
import com.macro.mall.dao.OmsOrderDao;
import com.macro.mall.dao.OmsOrderOperateHistoryDao;
import com.macro.mall.dto.*;
import com.macro.mall.mapper.OmsOrderItemMapper;
import com.macro.mall.mapper.OmsOrderMapper;
import com.macro.mall.mapper.OmsOrderOperateHistoryMapper;
import com.macro.mall.model.*;
import com.macro.mall.service.OmsOrderService;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.slf4j.Logger;
import java.util.stream.Collectors;


/**
 * 订单管理Service实现类
 * Created by macro on 2018/10/11.
 */
@Service
public class OmsOrderServiceImpl implements OmsOrderService {
    @Autowired
    private OmsOrderMapper orderMapper;
    @Autowired
    private OmsOrderDao orderDao;
    @Autowired
    private OmsOrderOperateHistoryDao orderOperateHistoryDao;
    @Autowired
    private OmsOrderOperateHistoryMapper orderOperateHistoryMapper;
    @Autowired
    private OmsOrderItemMapper orderItemMapper;

    private static final Logger LOGGER = LoggerFactory.getLogger(OmsOrderServiceImpl.class);

    @Override
    public List<OmsOrder> list(OmsOrderQueryParam queryParam, Integer pageSize, Integer pageNum) {
        PageHelper.startPage(pageNum, pageSize);
        return orderDao.getList(queryParam);
    }

    @Override
    public int delivery(List<OmsOrderDeliveryParam> deliveryParamList) {
        //批量发货
        int count = orderDao.delivery(deliveryParamList);
        //添加操作记录
        List<OmsOrderOperateHistory> operateHistoryList = deliveryParamList.stream()
                .map(omsOrderDeliveryParam -> {
                    OmsOrderOperateHistory history = new OmsOrderOperateHistory();
                    history.setOrderId(omsOrderDeliveryParam.getOrderId());
                    history.setCreateTime(new Date());
                    history.setOperateMan("后台管理员");
                    history.setOrderStatus(2);
                    history.setNote("完成发货");
                    return history;
                }).collect(Collectors.toList());
        orderOperateHistoryDao.insertList(operateHistoryList);
        return count;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int close(List<Long> ids, String note) {
        if (CollectionUtils.isEmpty(ids)) {
            return 0;
        }

        int closed = 0;
        List<OmsOrderOperateHistory> successHistories = new ArrayList<>();

        for (Long id : ids) {
            // ===== 0. 取订单：后面退券/退积分要用 couponId / useIntegration / memberId =====
            OmsOrder order = orderMapper.selectByPrimaryKey(id);
            if (order == null) {
                LOGGER.warn("订单 {} 不存在，跳过", id);
                continue;
            }
            Integer oldStatus = order.getStatus();

            // ===== 1. CAS 抢单：0 行 = 状态不允许（已发货/已完成/已关闭/已删），整单跳过 =====
            if (orderDao.closeIfClosable(id) == 0) {
                LOGGER.warn("订单 {} 状态 {} 不允许关闭，跳过", id, oldStatus);
                continue;
            }

            // ===== 2. 释放锁库存：逐 SKU 条件减（lock_stock >= qty 才减），0 行只告警 =====
            OmsOrderItemExample itemExample = new OmsOrderItemExample();
            itemExample.createCriteria().andOrderIdEqualTo(id);
            List<OmsOrderItem> items = orderItemMapper.selectByExample(itemExample);
            for (OmsOrderItem item : items) {
                int rows = orderDao.releaseSkuStockLock(item.getProductSkuId(), item.getProductQuantity());
                if (rows == 0) {
                    LOGGER.warn("订单 {} SKU {} 释放锁库存 0 行（可能已释放过，lock_stock 不足 {}）",
                            id, item.getProductSkuId(), item.getProductQuantity());
                }
            }

            // ===== 3. 退券：按 order_id 精确回滚；只有真的退掉一张才回退模板的 use_count =====
            if (order.getCouponId() != null) {
                int refunded = orderDao.refundCouponByOrderId(id);
                if (refunded > 0) {
                    orderDao.decrementCouponUseCount(order.getCouponId());
                } else {
                    LOGGER.warn("订单 {} 没有可回滚的券记录（老数据 order_id 为空 / 已退过）", id);
                }
            }

            // ===== 4. 退积分：useIntegration 可能为 null，必须先判空 =====
            if (order.getUseIntegration() != null && order.getUseIntegration() > 0) {
                orderDao.addIntegration(order.getMemberId(), order.getUseIntegration());
            }

            // ===== 5. 操作日志：只收集"真的关成功"的单 =====
            OmsOrderOperateHistory history = new OmsOrderOperateHistory();
            history.setOrderId(id);
            history.setCreateTime(new Date());
            history.setOperateMan("后台管理员");
            history.setOrderStatus(4);
            history.setNote("订单关闭:" + note + "（原状态:" + oldStatus + "）");
            successHistories.add(history);

            closed++;
        }

        // ===== 6. 批量写日志（只写成功的）=====
        if (!successHistories.isEmpty()) {
            orderOperateHistoryDao.insertList(successHistories);
        }

        // 返回"实际关闭的单数"，而不是 SQL 影响行数
        return closed;
    }

    @Override
    public int delete(List<Long> ids) {
        OmsOrder record = new OmsOrder();
        record.setDeleteStatus(1);
        OmsOrderExample example = new OmsOrderExample();
        example.createCriteria().andDeleteStatusEqualTo(0).andIdIn(ids);
        return orderMapper.updateByExampleSelective(record, example);
    }

    @Override
    public OmsOrderDetail detail(Long id) {
        return orderDao.getDetail(id);
    }

    @Override
    public int updateReceiverInfo(OmsReceiverInfoParam receiverInfoParam) {
        OmsOrder order = new OmsOrder();
        order.setId(receiverInfoParam.getOrderId());
        order.setReceiverName(receiverInfoParam.getReceiverName());
        order.setReceiverPhone(receiverInfoParam.getReceiverPhone());
        order.setReceiverPostCode(receiverInfoParam.getReceiverPostCode());
        order.setReceiverDetailAddress(receiverInfoParam.getReceiverDetailAddress());
        order.setReceiverProvince(receiverInfoParam.getReceiverProvince());
        order.setReceiverCity(receiverInfoParam.getReceiverCity());
        order.setReceiverRegion(receiverInfoParam.getReceiverRegion());
        order.setModifyTime(new Date());
        int count = orderMapper.updateByPrimaryKeySelective(order);
        //插入操作记录
        OmsOrderOperateHistory history = new OmsOrderOperateHistory();
        history.setOrderId(receiverInfoParam.getOrderId());
        history.setCreateTime(new Date());
        history.setOperateMan("后台管理员");
        history.setOrderStatus(receiverInfoParam.getStatus());
        history.setNote("修改收货人信息");
        orderOperateHistoryMapper.insert(history);
        return count;
    }

    @Override
    public int updateMoneyInfo(OmsMoneyInfoParam moneyInfoParam) {
        OmsOrder order = new OmsOrder();
        order.setId(moneyInfoParam.getOrderId());
        order.setFreightAmount(moneyInfoParam.getFreightAmount());
        order.setDiscountAmount(moneyInfoParam.getDiscountAmount());
        order.setModifyTime(new Date());
        int count = orderMapper.updateByPrimaryKeySelective(order);
        //插入操作记录
        OmsOrderOperateHistory history = new OmsOrderOperateHistory();
        history.setOrderId(moneyInfoParam.getOrderId());
        history.setCreateTime(new Date());
        history.setOperateMan("后台管理员");
        history.setOrderStatus(moneyInfoParam.getStatus());
        history.setNote("修改费用信息");
        orderOperateHistoryMapper.insert(history);
        return count;
    }

    @Override
    public int updateNote(Long id, String note, Integer status) {
        OmsOrder order = new OmsOrder();
        order.setId(id);
        order.setNote(note);
        order.setModifyTime(new Date());
        int count = orderMapper.updateByPrimaryKeySelective(order);
        OmsOrderOperateHistory history = new OmsOrderOperateHistory();
        history.setOrderId(id);
        history.setCreateTime(new Date());
        history.setOperateMan("后台管理员");
        history.setOrderStatus(status);
        history.setNote("修改备注信息："+note);
        orderOperateHistoryMapper.insert(history);
        return count;
    }
}
