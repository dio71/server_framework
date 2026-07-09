package s2.adapi.framework.cache;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import s2.adapi.framework.web.action.AbstractWebAction;
import s2.adapi.framework.web.action.WebActionForward;

public class CacheManagerWebAction extends AbstractWebAction {

    @Override
    public WebActionForward execute(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String key = request.getParameter("key");
        if (key == null || key.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        }
        else {
            CacheManager.getInstance().invalidate(key);
            response.setStatus(HttpServletResponse.SC_OK);
        }
        return null;
    }

}
