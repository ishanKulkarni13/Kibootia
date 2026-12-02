package com.kibootia.backend.platform.files;

import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import com.kibootia.backend.platform.ratelimit.RateLimitCategory;
import com.kibootia.backend.platform.ratelimit.RateLimitProvider;

/** The rate limit of uploading a file, shared by every module that keeps files (ADR 0057). */
@Component
public class UploadRateLimit implements RateLimitProvider {

	public static final RateLimitCategory UPLOADS = new RateLimitCategory("uploads", 30, Duration.ofMinutes(10));

	@Override
	public List<RateLimitCategory> categories() {
		return List.of(UPLOADS);
	}

}
