package com.web.api;


import com.web.service.MinhLongBookCrawlerService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/crawler")
@RequiredArgsConstructor
public class CrawlerController {

    private final MinhLongBookCrawlerService crawlerService;

    @GetMapping("/minhlongbook/page/{page}")
    public Map<String, Object> crawlPage(@PathVariable int page) throws InterruptedException {
        int saved = crawlerService.crawlPage(page);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("page", page);
        result.put("savedProducts", saved);
        return result;
    }


}