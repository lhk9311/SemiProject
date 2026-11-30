package hk.login.controller;

import sp.util.config.AppConfig;

import java.net.URLEncoder;

import sp.common.controller.AbstractController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class KakaoLoginStartController extends AbstractController {

    @Override
    public void execute(HttpServletRequest request, HttpServletResponse response) throws Exception {

        String clientId = AppConfig.get("kakao.client-id"); // 카카오REST_API_KEY

        // 로컬 / 운영(도메인) 주소는 secret.properties 의 kakao.redirect-uri 로 관리
        String redirectURI = AppConfig.get("kakao.redirect-uri");

        String apiURL = "https://kauth.kakao.com/oauth/authorize"
                      + "?response_type=code"
                      + "&client_id=" + clientId
                      + "&redirect_uri=" + redirectURI;

        super.setRedirect(true);
        super.setViewPage(apiURL);
    }
}
