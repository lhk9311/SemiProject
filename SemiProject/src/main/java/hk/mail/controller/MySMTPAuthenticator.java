package hk.mail.controller;

import sp.util.config.AppConfig;

import javax.mail.Authenticator;
import javax.mail.PasswordAuthentication;

public class MySMTPAuthenticator extends Authenticator {

	@Override
    public PasswordAuthentication getPasswordAuthentication() {
   
      // Gmail 의 경우 @gmail.com 을 제외한 아이디만 입력한다.
      return new PasswordAuthentication(AppConfig.get("mail.hk.username"), AppConfig.get("mail.hk.password"));
       // 앱 비밀번호는 Google에 로그인 하기위한 앱비밀번호 이다.
    }
}
