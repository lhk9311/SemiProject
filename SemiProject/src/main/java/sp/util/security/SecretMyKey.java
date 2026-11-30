package sp.util.security;

import sp.util.config.AppConfig;

public class SecretMyKey {
	
	public final static String KEY = AppConfig.get("aes.key");
}
