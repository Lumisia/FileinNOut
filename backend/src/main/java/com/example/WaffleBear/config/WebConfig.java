package com.example.WaffleBear.config;


import com.example.WaffleBear.common.resilience.RequestDeadlineInterceptor;
import com.example.WaffleBear.config.interceptor.CheckRoomAuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {
    private final CheckRoomAuthInterceptor checkRoomAuthInterceptor;
    private final RequestDeadlineInterceptor requestDeadlineInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 요청 기한이 이미 지났으면 컨트롤러를 시작하지 않는다(503). 다른 인터셉터보다 먼저 둔다.
        registry.addInterceptor(requestDeadlineInterceptor)
                .addPathPatterns("/**");


        // 채팅방 상세 페이지나 관련 API 호출 시 권한 체크
        // 현재는 /chat/room/{id} 경로에 대해 적용
        registry.addInterceptor(checkRoomAuthInterceptor)
                .addPathPatterns("/chat/{roomidx}/**");
    }
}
