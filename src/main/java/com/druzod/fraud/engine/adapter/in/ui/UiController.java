package com.druzod.fraud.engine.adapter.in.ui;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the operator UI.
 *
 * <p>The page itself is a static asset ({@code classpath:/static/index.html}, served by
 * Spring's resource handling together with {@code app.js}/{@code app.css} — vanilla JS,
 * no build step, no CDN). This controller only forwards {@code /} to it so the UI is
 * reachable at the root path. It holds no business logic and calls no use case.
 */
@Controller
public class UiController {

    @GetMapping("/")
    public String index() {
        return "forward:/index.html";
    }
}
