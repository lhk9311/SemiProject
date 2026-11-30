package sp.common.controller;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

@WebServlet(
    description = "사용자가 웹에서 *.sp 을 했을 경우 이 서블릿이 응답을 해주도록 한다.",
    urlPatterns = { "*.sp" }
)
@MultipartConfig(
    fileSizeThreshold = 1024 * 1024 * 1,
    maxFileSize      = 1024 * 1024 * 10,
    maxRequestSize   = 1024 * 1024 * 50
)
public class FrontController extends HttpServlet {

    private static final long serialVersionUID = 1L;

    /*
        URI → 컨트롤러 "클래스" 매핑.

        서블릿은 컨테이너(Tomcat)에 인스턴스가 하나만 생성되고,
        동시에 들어온 요청들을 여러 스레드가 이 인스턴스 하나로 처리한다.

        예전에는 init()에서 컨트롤러 "객체"를 만들어 Map 에 넣어두고 모든 요청이 공유했는데,
        AbstractController 의 isRedirect / viewPage 필드와
        DAO 의 conn / pstmt / rs 필드가 스레드 간에 섞이는 문제가 있었다.

        그래서 init()에서는 클래스 정보만 읽어두고(무거운 작업은 1회),
        요청마다 컨트롤러 객체를 새로 만들어서(요청별 상태 분리) 실행한다.
        이 Map 은 init() 이후 읽기만 하므로 여러 스레드가 공유해도 안전하다.
    */
    private final Map<String, Class<? extends AbstractController>> cmdMap = new HashMap<>();

    @Override
    public void init(ServletConfig config) throws ServletException {

        super.init(config);

        String props = getServletContext().getRealPath("/WEB-INF/Command.properties");

        try (FileInputStream fis = new FileInputStream(props)) {

            Properties pr = new Properties();
            pr.load(fis);

            Enumeration<Object> en = pr.keys();
            while (en.hasMoreElements()) {
                String key = (String) en.nextElement();
                String className = pr.getProperty(key);

                if (className == null) continue;

                try {
                    Class<?> cls = Class.forName(className.trim());
                    cmdMap.put(key, cls.asSubclass(AbstractController.class));
                } catch (ClassNotFoundException e) {
                    System.out.println(">> 문자열로 명명되어진 클래스가 존재하지 않습니다. : " + className + " <<");
                } catch (ClassCastException e) {
                    System.out.println(">> AbstractController 를 상속하지 않은 클래스입니다. : " + className + " <<");
                }
            }

        } catch (IOException e) {
            // 매핑 파일을 못 읽으면 모든 요청이 실패하므로 서블릿 초기화 자체를 실패시킨다.
            throw new ServletException("Command.properties 를 읽을 수 없습니다.", e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {

        String key = request.getRequestURI().substring(request.getContextPath().length());
        Class<? extends AbstractController> cls = cmdMap.get(key);

        if (cls == null) {
            System.out.println(">>> " + key + " 은 URI 패턴에 매핑된 클래스는 없습니다. <<<");
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        try {
            // 요청마다 새 컨트롤러 → viewPage / isRedirect / DAO 가 이 요청 전용이 된다.
            AbstractController action = cls.getDeclaredConstructor().newInstance();

            action.execute(request, response);

            String viewPage = action.getViewPage();

            // 컨트롤러가 JSON 등을 직접 응답한 경우(viewPage == null)에는 이동하지 않는다.
            if (viewPage == null || response.isCommitted()) {
                return;
            }

            if (action.isRedirect()) {
                // 브라우저에게 새 URL 로 다시 요청하라고 응답 → request 스코프는 사라진다.
                response.sendRedirect(viewPage);
            } else {
                // 서버 내부에서 JSP 로 넘김 → 같은 request 를 그대로 사용한다.
                RequestDispatcher dispatcher = request.getRequestDispatcher(viewPage);
                dispatcher.forward(request, response);
            }

        } catch (Exception e) {
            e.printStackTrace();
            if (!response.isCommitted()) {
                request.getRequestDispatcher("/WEB-INF/error.jsp").forward(request, response);
            }
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        doGet(request, response);
    }
}
