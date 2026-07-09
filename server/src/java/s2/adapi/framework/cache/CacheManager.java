package s2.adapi.framework.cache;

import java.util.concurrent.ConcurrentHashMap;

public class CacheManager {

    // Key는 캐시 키(String), Value는 실제 데이터(Object)
    private final ConcurrentHashMap<String, Object> cacheMap = new ConcurrentHashMap<>();

    // Private 생성자로 외부 인스턴스화 차단
    private CacheManager() {}

    // LazyHolder 클래스를 이용한 Thread-safe 싱글톤 구현
    private static class LazyHolder {
        private static final CacheManager INSTANCE = new CacheManager();
    }

    // 싱글톤 인스턴스 반환
    public static CacheManager getInstance() {
        return LazyHolder.INSTANCE;
    }

    /**
     * 캐시 데이터를 저장합니다. (set)
     */
    public void set(String key, Object value) {
        if (key != null && value != null) {
            cacheMap.put(key, value);
        }
    }

    /**
     * 캐시에서 데이터를 꺼내옵니다. (get)
     * 데이터가 없으면 null을 반환하므로 호출부에서 null 체크로 유효성을 판단합니다.
     */
    public Object get(String key) {
        if (key == null) return null;
        return cacheMap.get(key);
    }

    /**
     * 캐시 데이터를 삭제(무효화)합니다. (invalidate)
     */
    public void invalidate(String key) {
        if (key != null) {
            cacheMap.remove(key);
        }
    }

    /**
     * 전체 캐시 삭제
     */
    public void clear() {
        cacheMap.clear();
    }
}
