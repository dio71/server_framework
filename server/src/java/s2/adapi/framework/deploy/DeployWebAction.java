package s2.adapi.framework.deploy;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import s2.adapi.framework.vo.ValueObject;
import s2.adapi.framework.web.action.AbstractWebAction;
import s2.adapi.framework.web.action.WebActionForward;

// 배포기능을 제공한다. 프로젝트별로 작성되었던 코드를 프레임워크로 가져옴 (2025.01.24)
public class DeployWebAction extends AbstractWebAction {
	    
    private static final Logger log = LoggerFactory.getLogger(DeployWebAction.class);
    
    // 배포를 허용할 IP 목록을 설정에서 못 찾았을 때 참고할 환경변수 이름.
    // 설정 파일(svcdef)을 고치면 war 를 다시 올려야 하지만, 환경변수는 기동 스크립트만 고치면 되므로
    // 운영 중에 허용 IP 를 바꾸기 쉽도록 폴백 경로를 둔다.
    private static final String ALLOW_IPS_ENV = "S2_DEPLOY_ALLOW_IPS";

    private String deployPasscode = "passcode";
    private String jarDirPath = null;

    private String allowIpsConfig = null;
    private volatile List<String> allowIpList = null; // 최초 호출 때 한 번 만든다

    public void setPasscode(String code) {
        deployPasscode = code;
    }

    public void setJarDir(String path) {
        jarDirPath = path;
    }

    /**
     * 배포를 허용할 클라이언트 IP 목록. 쉼표로 구분한다.
     * 뒤가 * 이면 앞부분만 비교한다. (예: "10.1.2.3, 211.33.44.*")
     *
     * 설정하지 않으면 환경변수 S2_DEPLOY_ALLOW_IPS 를 참고하고,
     * 그것도 없으면 모든 요청을 거절한다.
     */
    public void setAllowIps(String ips) {
        allowIpsConfig = ips;
        allowIpList = null;
    }

	@Override
	public WebActionForward execute(HttpServletRequest request, HttpServletResponse response) throws Exception {

        // 허용된 주소에서 온 요청인지 먼저 본다.
        // passcode 검사보다 앞에 두어, 허용되지 않은 곳에서 올라오는 jar 는 읽지도 않는다.
        String clientIp = resolveClientIp(request);

        if (!isAllowedAddress(clientIp)) {
            log.error("Deploy denied. client ip = " + clientIp);

            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.getWriter().print("Deploy is not allowed from this address. (" + clientIp + ")");

            return null;
        }

		ValueObject paramVO = getRequestParamAsVO(request);
        
        ValueObject fileVO = getAttachFileAsVO(request, "file");
        
        String resultMessage = "Missing parameters or file.";

        if(paramVO.size() > 0) {
            String passcode = paramVO.getString("passcode");
            String sysCode = paramVO.getString("sys_code");
            String fileNm = paramVO.getString("file_nm");

            if (fileVO.size() > 0) {
                resultMessage = deploy(passcode, sysCode, fileNm, (byte[]) fileVO.get("data"));
            }
        }
        
        response.getWriter().printf(resultMessage);

        return null;
	}
	
    /**
     * 요청을 보낸 클라이언트의 IP 를 구한다.
     *
     * 앞단에 nginx 같은 프록시가 있으면 getRemoteAddr() 은 프록시 주소(루프백)가 되므로 헤더를 봐야 한다.
     * 단 헤더는 클라이언트가 마음대로 넣을 수 있으므로, 프록시를 거쳐 들어온 요청일 때만 믿는다.
     * 프록시가 X-Real-IP 를 항상 덮어쓰기 때문에 그 경우에는 위조할 수 없다.
     *
     * ⚠️ 프록시가 다른 장비에 있어서 접속 주소가 루프백이 아니면 헤더를 믿지 않고 그 주소로 판단한다.
     *    그 구성에서는 프록시 장비의 IP 를 허용 목록에 넣어야 하는데, 그러면 모든 외부 요청이
     *    통과되므로 프록시 쪽에서 따로 막아야 한다.
     */
    private static String resolveClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();

        if (!isLoopbackAddress(remoteAddr)) {
            // 프록시를 거치지 않고 직접 들어온 요청이다. 헤더는 믿을 수 없다.
            return remoteAddr;
        }

        String realIp = request.getHeader("X-Real-IP");
        if (isNotEmpty(realIp)) {
            return realIp.trim();
        }

        // X-Forwarded-For 는 "클라이언트, 프록시1, 프록시2" 형태라 맨 앞이 원 클라이언트다.
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (isNotEmpty(forwardedFor)) {
            int comma = forwardedFor.indexOf(',');

            return (comma > 0 ? forwardedFor.substring(0, comma) : forwardedFor).trim();
        }

        return remoteAddr;
    }

    private static boolean isLoopbackAddress(String address) {
        return "127.0.0.1".equals(address)
                || "::1".equals(address)
                || "0:0:0:0:0:0:0:1".equals(address);
    }

    private boolean isAllowedAddress(String clientIp) {
        if (clientIp == null) {
            return false;
        }

        for (String pattern : getAllowIpList()) {
            if (pattern.endsWith("*")) {
                if (clientIp.startsWith(pattern.substring(0, pattern.length() - 1))) {
                    return true;
                }
            }
            else if (pattern.equals(clientIp)) {
                return true;
            }
        }

        return false;
    }

    /**
     * 허용 IP 목록. 설정(allowIps) 이 없으면 환경변수를 본다.
     *
     * ⚠️ 둘 다 없으면 빈 목록이 되어 모든 배포가 거절된다.
     *    설정을 빠뜨린 노드가 조용히 열려 있는 것보다, 배포가 막혀서 바로 드러나는 편이 안전하다.
     */
    private List<String> getAllowIpList() {
        List<String> cached = allowIpList;

        if (cached != null) {
            return cached;
        }

        String config = allowIpsConfig;
        if (!isNotEmpty(config)) {
            config = System.getenv(ALLOW_IPS_ENV);
        }

        List<String> parsed = new ArrayList<String>();

        if (isNotEmpty(config)) {
            for (String token : config.split(",")) {
                if (isNotEmpty(token)) {
                    parsed.add(token.trim());
                }
            }
        }

        if (parsed.isEmpty()) {
            log.error("Deploy is disabled. No allowed IP is configured."
                    + " Set the 'allowIps' property or the " + ALLOW_IPS_ENV + " environment variable.");
        }
        else {
            log.info("Deploy is allowed from " + parsed);
        }

        allowIpList = parsed;

        return parsed;
    }

    private static boolean isNotEmpty(String value) {
        return value != null && value.trim().length() > 0;
    }

    /**
     * 배포 디렉터리 밖을 가리키지 않는 이름인지 확인한다.
     *
     * sys_code 와 file_nm 은 요청이 보낸 값 그대로 경로를 만드는 데 쓰이므로,
     * ".." 나 구분자가 들어오면 배포 디렉터리 밖에 파일을 쓸 수 있다.
     * 둘 다 디렉터리명/파일명 한 조각이어야 하므로 구분자가 들어올 일이 없다.
     */
    private static boolean isSafePathName(String name) {
        if (!isNotEmpty(name)) {
            return false;
        }

        if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) {
            return false;
        }

        // "..", "...", 앞뒤 공백만으로 상위 디렉터리를 가리키는 경우까지 막는다.
        String trimmed = name.trim();

        return !trimmed.isEmpty() && !trimmed.equals(".") && !trimmed.startsWith("..");
    }

	private String deploy(String passcode, String systemCode, String filename, byte[] jarBytes) {
        if (!deployPasscode.equals(passcode)) {
            return "Invalid passcode.";
        }

        if (!isSafePathName(systemCode) || !isSafePathName(filename)) {
            log.error("Deploy denied. invalid name. sys_code = " + systemCode + ", file_nm = " + filename);

            return "Invalid sys_code or file_nm.";
        }

        String resultMessage = "deploy completed.";
        FileOutputStream fos = null;

        try {
            File jarDir = new File(jarDirPath, systemCode);
            
            if (!jarDir.exists() || !jarDir.isDirectory()) {
                resultMessage = "deploy failed : " + jarDir.getPath() + " is not exist or is not a directory.";
                log.error(resultMessage);
                
                return resultMessage;
            }
            
            File jarFile = new File(jarDir, filename);
        
            fos = new FileOutputStream(jarFile);
            fos.write(jarBytes);
            fos.close();
        } 
        catch (IOException e) {
            resultMessage = "deploy failed with an error : " + e.getMessage();
            log.error(resultMessage);
        }
        
        return resultMessage;
    }

}
