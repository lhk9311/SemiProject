package hk.login.controller;

import sp.util.config.AppConfig;

import java.net.URLEncoder;
import java.util.UUID;

import sp.common.controller.AbstractController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

public class NaverLoginStartController extends AbstractController {

    @Override
    public void execute(HttpServletRequest request, HttpServletResponse response) throws Exception {

        String clientId = AppConfig.get("naver.client-id"); // 네이버ClientId

        // ★ 네이버 개발자센터에 등록한 Redirect URI 그대로
        
        // 로컬 / 운영(도메인) 주소는 secret.properties 의 naver.redirect-uri 로 관리
        String redirectURI = URLEncoder.encode(AppConfig.get("naver.redirect-uri"), "UTF-8");

        // state는 필수(보안)
        String state = UUID.randomUUID().toString();
        HttpSession session = request.getSession();
        session.setAttribute("NAVER_STATE", state);

        String apiURL = "https://nid.naver.com/oauth2.0/authorize"
                      + "?response_type=code"
                      + "&client_id=" + clientId
                      + "&redirect_uri=" + redirectURI
                      + "&state=" + state;

        super.setRedirect(true);
        super.setViewPage(apiURL);
        // 상기 url로 이동함. 
    }
}
