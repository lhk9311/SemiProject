package sp.util.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/*
    API 키, 비밀번호 같은 민감한 값을 소스코드 대신 secret.properties 에서 읽어온다.

    - secret.properties 는 .gitignore 에 등록되어 있어 GitHub 에 올라가지 않는다.
    - src/main/java/secret.properties.example 을 복사해서 secret.properties 를 만들고 값을 채우면 된다.
    - src/main/java 아래에 두면 빌드 시 WEB-INF/classes 로 복사되므로 클래스패스에서 읽을 수 있다.
*/
public final class AppConfig {

    private static final String FILE_NAME = "secret.properties";
    private static final Properties PROPS = load();

    private AppConfig() {}

    private static Properties load() {
        Properties props = new Properties();

        try (InputStream in = AppConfig.class.getClassLoader().getResourceAsStream(FILE_NAME)) {
            if (in == null) {
                System.out.println(">> " + FILE_NAME + " 파일이 없습니다. "
                        + "src/main/java/secret.properties.example 을 복사해서 만들어주세요. <<");
                return props;
            }
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            e.printStackTrace();
        }
        return props;
    }

    /** 값이 없으면 어떤 키가 빠졌는지 바로 알 수 있도록 예외를 던진다. */
    public static String get(String key) {
        String value = PROPS.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException(FILE_NAME + " 에 '" + key + "' 값이 없습니다.");
        }
        return value.trim();
    }
}
