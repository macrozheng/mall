package com.macro.mall.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PmsProductAttributeParamTest {

    @Test
    void requiresCategoryIdAndNonEmptyName() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            PmsProductAttributeParam param = new PmsProductAttributeParam();
            param.setName("color");

            var violations = validator.validate(param);
            assertEquals(1, violations.size());
            assertEquals("productAttributeCategoryId", violations.iterator().next().getPropertyPath().toString());

            param.setProductAttributeCategoryId(1L);
            assertTrue(validator.validate(param).isEmpty());

            param.setName("");
            violations = validator.validate(param);
            assertEquals(1, violations.size());
            assertEquals("name", violations.iterator().next().getPropertyPath().toString());
        }
    }
}
