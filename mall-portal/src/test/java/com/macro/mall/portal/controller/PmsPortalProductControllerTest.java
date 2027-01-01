package com.macro.mall.portal.controller;

import com.macro.mall.portal.service.PmsPortalProductService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@ExtendWith(MockitoExtension.class)
class PmsPortalProductControllerTest {

    @Mock
    private PmsPortalProductService portalProductService;
    @InjectMocks
    private PmsPortalProductController controller;

    @Test
    void searchDefaultsToFirstPage() throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/product/search"));

        verify(portalProductService).search(null, null, null, 1, 5, 0);
    }
}
