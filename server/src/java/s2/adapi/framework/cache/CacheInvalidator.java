package s2.adapi.framework.cache;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class CacheInvalidator {
    // 무효화 요청을 보낼 App 서버들의 URL 리스트
    private final List<String> urls = new ArrayList<>();
    
    // HTTP 요청을 보낼 클라이언트 객체 (Thread-safe)
    private final HttpClient httpClient;

    public CacheInvalidator() {
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public void setUrl(String url) {
        if (url != null && !url.isEmpty()) {
            urls.add(url);
        }
    }

    /**
     * 등록된 모든 urls에 key 파라미터를 추가하여 무효화 요청을 보냅니다.
     * 각 서버로의 요청은 비동기(Async)로 실행되어 Adm 서버의 성능 저하를 방지합니다.
     * * @param key 무효화할 캐시 키 (예: "code:group:10")
     */
    public void invalidate(String key) {
        if (key == null || urls == null || urls.isEmpty()) {
            return;
        }

        // URL 파라미터 안전 처리를 위한 인코딩 (공백이나 특수문자 대비)
        String encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8);

        for (String baseUrl : urls) {
            try {
                // 각 URL 뒤에 ?key=값 형태로 쿼리 스트링 결합
                String fullUrl = baseUrl + "?key=" + encodedKey;

                // GET 방식의 요청 생성 (POST 방식을 원하시면 .POST()로 변경 가능)
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(fullUrl))
                        .header("Accept", "application/json")
                        .GET()
                        .build();

                // sendAsync를 통해 논블로킹(Non-blocking) 비동기 호출 수행
                httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                        .thenAccept(response -> {
                            if (response.statusCode() != 200) {
                                System.err.println("[CacheInvalidator] 경고 - " + baseUrl + " 응답 코드: " + response.statusCode());
                            }
                        })
                        .exceptionally(ex -> {
                            System.err.println("[CacheInvalidator] 에러 - " + baseUrl + " 호출 실패: " + ex.getMessage());
                            return null;
                        });

            } catch (Exception e) {
                System.err.println("[CacheInvalidator] 요청 생성 실패: " + baseUrl + ", 원인: " + e.getMessage());
            }
        }
    }
}
