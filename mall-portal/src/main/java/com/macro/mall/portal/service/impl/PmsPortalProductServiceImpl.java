package com.macro.mall.portal.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.github.pagehelper.PageHelper;
import com.macro.mall.common.constant.RedisKeyConst;
import com.macro.mall.mapper.*;
import com.macro.mall.model.*;
import com.macro.mall.portal.dao.PortalProductDao;
import com.macro.mall.portal.domain.PmsPortalProductDetail;
import com.macro.mall.portal.domain.PmsProductCategoryNode;
import com.macro.mall.portal.service.PmsPortalProductService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 前台订单管理Service实现类
 * Created by macro on 2020/4/6.
 */
@Service
public class PmsPortalProductServiceImpl implements PmsPortalProductService {

    /** 空值标记：防止缓存穿透（DB 里确实没有这个商品） */
    private static final String NULL_MARK = "__NULL__";
    /** 空值标记 TTL：60 秒，够挡住爬虫的重复请求，又不至于让"刚上架"的商品长时间查不到 */
    private static final long NULL_MARK_TTL = 60L;
    /** 互斥锁 TTL：3 秒，需大于一次重建耗时 */
    private static final long LOCK_TTL_SECONDS = 3L;
    /** 未抢到锁时的轮询次数与间隔（5 × 50ms = 250ms） */
    private static final int WAIT_RETRY_TIMES = 5;
    private static final long WAIT_RETRY_INTERVAL_MS = 50L;
    /** 静态部分缓存 TTL：30 分钟 + 0~300 秒随机抖动（防雪崩） */
    private static final int CACHE_TTL_BASE_SECONDS = 30 * 60;
    private static final int CACHE_TTL_JITTER_SECONDS = 300;

    /** 释放锁必须比对 value，避免删掉别人的锁（锁超时后被其他线程重新获取） */
    private static final String UNLOCK_LUA =
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end";

    @Autowired
    private PmsProductMapper productMapper;
    @Autowired
    private PmsProductCategoryMapper productCategoryMapper;
    @Autowired
    private PmsBrandMapper brandMapper;
    @Autowired
    private PmsProductAttributeMapper productAttributeMapper;
    @Autowired
    private PmsProductAttributeValueMapper productAttributeValueMapper;
    @Autowired
    private PmsSkuStockMapper skuStockMapper;
    @Autowired
    private PmsProductLadderMapper productLadderMapper;
    @Autowired
    private PmsProductFullReductionMapper productFullReductionMapper;
    @Autowired
    private PortalProductDao portalProductDao;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public List<PmsProduct> search(String keyword, Long brandId, Long productCategoryId, Integer pageNum, Integer pageSize, Integer sort) {
        PageHelper.startPage(pageNum, pageSize);
        PmsProductExample example = new PmsProductExample();
        PmsProductExample.Criteria criteria = example.createCriteria();
        criteria.andDeleteStatusEqualTo(0);
        criteria.andPublishStatusEqualTo(1);
        if (StrUtil.isNotEmpty(keyword)) {
            criteria.andNameLike("%" + keyword + "%");
        }
        if (brandId != null) {
            criteria.andBrandIdEqualTo(brandId);
        }
        if (productCategoryId != null) {
            criteria.andProductCategoryIdEqualTo(productCategoryId);
        }
        //1->按新品；2->按销量；3->价格从低到高；4->价格从高到低
        if (sort == 1) {
            example.setOrderByClause("id desc");
        } else if (sort == 2) {
            example.setOrderByClause("sale desc");
        } else if (sort == 3) {
            example.setOrderByClause("price asc");
        } else if (sort == 4) {
            example.setOrderByClause("price desc");
        }
        return productMapper.selectByExample(example);
    }

    @Override
    public List<PmsProductCategoryNode> categoryTreeList() {
        PmsProductCategoryExample example = new PmsProductCategoryExample();
        List<PmsProductCategory> allList = productCategoryMapper.selectByExample(example);
        List<PmsProductCategoryNode> result = allList.stream()
                .filter(item -> item.getParentId().equals(0L))
                .map(item -> covert(item, allList))
                .collect(Collectors.toList());
        return result;
    }

    /**
     * 商品详情：Cache Aside + 防穿透（空值标记）+ 防击穿（互斥锁 + 短轮询）+ 防雪崩（TTL 抖动）
     * <p>
     * 缓存只存"静态部分"（SPU/品牌/属性/阶梯价/满减/可用券），
     * skuStockList 永远实时查 —— 否则详情页库存会失真，出现"显示有货但下不了单"。
     */
    @Override
    public PmsPortalProductDetail detail(Long id) {
        String detailKey = RedisKeyConst.PRODUCT_DETAIL_PREFIX + id;
        String lockKey = RedisKeyConst.LOCK_PRODUCT_PREFIX + id;

        // 先读缓存
        String json = stringRedisTemplate.opsForValue().get(detailKey);
        if (json != null) {
            if (NULL_MARK.equals(json)) {
                return null;                                  // 空值标记：直接返回，不打 DB（防穿透）
            }
            return withRealtimeSku(JSONUtil.toBean(json, PmsPortalProductDetail.class), id);
        }

        // 缓存未命中：抢互斥锁重建
        String lockValue = UUID.randomUUID().toString();
        Boolean locked = stringRedisTemplate.opsForValue()
                .setIfAbsent(lockKey, lockValue, Duration.ofSeconds(LOCK_TTL_SECONDS));

        if (Boolean.TRUE.equals(locked)) {
            try {
                // 二次检查
                String again = stringRedisTemplate.opsForValue().get(detailKey);
                if (again != null) {
                    if (NULL_MARK.equals(again)) {
                        return null;
                    }
                    return withRealtimeSku(JSONUtil.toBean(again, PmsPortalProductDetail.class), id);
                }

                // 查 DB 组装完整对象
                PmsPortalProductDetail fresh = loadFromDB(id);
                if (fresh == null) {
                    // 商品确实不存在：写空值标记防穿透
                    stringRedisTemplate.opsForValue()
                            .set(detailKey, NULL_MARK, NULL_MARK_TTL, TimeUnit.SECONDS);
                    return null;
                }

                // ②-3 写缓存（只写静态部分）
                cacheStaticPart(detailKey, fresh);

                return withRealtimeSku(fresh, id);
            } finally {
                releaseLock(lockKey, lockValue);
            }
        }

        // 没抢到锁就短轮询等待
        for (int i = 0; i < WAIT_RETRY_TIMES; i++) {
            try {
                Thread.sleep(WAIT_RETRY_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            String retry = stringRedisTemplate.opsForValue().get(detailKey);
            if (retry != null) {
                if (NULL_MARK.equals(retry)) {
                    return null;
                }
                return withRealtimeSku(JSONUtil.toBean(retry, PmsPortalProductDetail.class), id);
            }
        }

        // 兜底：等不到就直接回源，绝不返回 null
        // 注意：这里【不写缓存】，避免与持锁线程并发写导致覆盖
        PmsPortalProductDetail fallback = loadFromDB(id);
        if (fallback == null) {
            return null;
        }
        return withRealtimeSku(fallback, id);
    }

    /**
     * 初始对象转化为节点对象
     */
    private PmsProductCategoryNode covert(PmsProductCategory item, List<PmsProductCategory> allList) {
        PmsProductCategoryNode node = new PmsProductCategoryNode();
        BeanUtils.copyProperties(item, node);
        List<PmsProductCategoryNode> children = allList.stream()
                .filter(subItem -> subItem.getParentId().equals(item.getId()))
                .map(subItem -> covert(subItem, allList)).collect(Collectors.toList());
        node.setChildren(children);
        return node;
    }

    /**
     * 从 DB 组装完整的商品详情（不含 skuStockList —— 库存由 withRealtimeSku 实时补齐）
     *
     * @return 商品不存在时返回 null
     */
    private PmsPortalProductDetail loadFromDB(Long id) {
        PmsProduct product = productMapper.selectByPrimaryKey(id);
        if (product == null) {
            return null;
        }
        PmsPortalProductDetail result = new PmsPortalProductDetail();
        result.setProduct(product);

        //获取品牌信息
        PmsBrand brand = brandMapper.selectByPrimaryKey(product.getBrandId());
        result.setBrand(brand);

        //获取商品属性信息
        PmsProductAttributeExample attributeExample = new PmsProductAttributeExample();
        attributeExample.createCriteria().andProductAttributeCategoryIdEqualTo(product.getProductAttributeCategoryId());
        List<PmsProductAttribute> productAttributeList = productAttributeMapper.selectByExample(attributeExample);
        result.setProductAttributeList(productAttributeList);

        //获取商品属性值信息
        if (CollUtil.isNotEmpty(productAttributeList)) {
            List<Long> attributeIds = productAttributeList.stream()
                    .map(PmsProductAttribute::getId).collect(Collectors.toList());
            PmsProductAttributeValueExample attributeValueExample = new PmsProductAttributeValueExample();
            attributeValueExample.createCriteria().andProductIdEqualTo(product.getId())
                    .andProductAttributeIdIn(attributeIds);
            List<PmsProductAttributeValue> productAttributeValueList =
                    productAttributeValueMapper.selectByExample(attributeValueExample);
            result.setProductAttributeValueList(productAttributeValueList);
        }

        //商品阶梯价格设置
        if (product.getPromotionType() != null && product.getPromotionType() == 3) {
            PmsProductLadderExample ladderExample = new PmsProductLadderExample();
            ladderExample.createCriteria().andProductIdEqualTo(product.getId());
            List<PmsProductLadder> productLadderList = productLadderMapper.selectByExample(ladderExample);
            result.setProductLadderList(productLadderList);
        }

        //商品满减价格设置
        if (product.getPromotionType() != null && product.getPromotionType() == 4) {
            PmsProductFullReductionExample fullReductionExample = new PmsProductFullReductionExample();
            fullReductionExample.createCriteria().andProductIdEqualTo(product.getId());
            List<PmsProductFullReduction> productFullReductionList =
                    productFullReductionMapper.selectByExample(fullReductionExample);
            result.setProductFullReductionList(productFullReductionList);
        }

        //商品可用优惠券
        result.setCouponList(portalProductDao.getAvailableCouponList(product.getId(), product.getProductCategoryId()));

        return result;
    }

    /**
     * 写缓存：只缓存静态部分，skuStockList 置空（库存必须实时）
     * TTL = 30min + 随机抖动，避免大量 key 同时过期造成雪崩
     */
    private void cacheStaticPart(String detailKey, PmsPortalProductDetail detail) {
        PmsPortalProductDetail toCache = new PmsPortalProductDetail();
        BeanUtils.copyProperties(detail, toCache);
        toCache.setSkuStockList(null);   // 关键：库存不进缓存
        int ttl = CACHE_TTL_BASE_SECONDS + RandomUtil.randomInt(0, CACHE_TTL_JITTER_SECONDS);
        stringRedisTemplate.opsForValue()
                .set(detailKey, JSONUtil.toJsonStr(toCache), ttl, TimeUnit.SECONDS);
    }

    /**
     * 补齐实时库存：无论命中缓存还是回源，库存都必须从 DB 实时读
     */
    private PmsPortalProductDetail withRealtimeSku(PmsPortalProductDetail detail, Long productId) {
        PmsSkuStockExample skuExample = new PmsSkuStockExample();
        skuExample.createCriteria().andProductIdEqualTo(productId);
        skuExample.setOrderByClause("id asc");
        List<PmsSkuStock> skuStockList = skuStockMapper.selectByExample(skuExample);
        detail.setSkuStockList(skuStockList);
        return detail;
    }

    /**
     * 释放锁：Lua 比对 value 后再删除，避免误删别人的锁
     */
    private void releaseLock(String lockKey, String lockValue) {
        try {
            stringRedisTemplate.execute(
                    new DefaultRedisScript<>(UNLOCK_LUA, Long.class),
                    Collections.singletonList(lockKey), lockValue);
        } catch (Exception e) {
            // 释放失败不影响业务，等锁 TTL 自动过期
        }
    }
}
