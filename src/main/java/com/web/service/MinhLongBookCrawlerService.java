package com.web.service;

import com.web.entity.Category;
import com.web.entity.Product;
import com.web.entity.ProductCategory;
import com.web.entity.ProductImage;
import com.web.repository.CategoryRepository;
import com.web.repository.ProductCategoryRepository;
import com.web.repository.ProductImageRepository;
import com.web.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class MinhLongBookCrawlerService {

    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ProductCategoryRepository productCategoryRepository;

    private static final String BASE_URL = "https://minhlongbook.vn";
    private static final String COLLECTION_URL = BASE_URL + "/collections/san-pham-ban-chay?page=%d";

    private static final int THREAD_COUNT = 5;
    private static final int TIMEOUT_MS = 15000;
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    private List<Category> cachedCategories;

    private List<Category> getCategories() {
        if (cachedCategories == null) {
            cachedCategories = categoryRepository.findAll();
            log.info("Đã tải {} categories từ database", cachedCategories.size());
        }
        return cachedCategories;
    }

    private List<Category> getRandomCategories() {
        List<Category> allCategories = getCategories();
        if (allCategories.size() < 3) {
            log.warn("Chỉ có {} categories trong DB, không đủ 3", allCategories.size());
            return new ArrayList<>(allCategories);
        }

        // Random 3 category khác nhau
        List<Category> shuffled = new ArrayList<>(allCategories);
        Collections.shuffle(shuffled);
        return shuffled.subList(0, 3);
    }

    private void saveProductCategories(Product product, List<Category> categories) {
        for (Category category : categories) {
            ProductCategory productCategory = new ProductCategory();
            productCategory.setProduct(product);
            productCategory.setCategory(category);
            productCategoryRepository.save(productCategory);
        }
        log.info("    Đã gán {} categories cho sản phẩm: {}", categories.size(), product.getName());
    }


    // ==================== CRAWL DANH SÁCH ====================

    public int crawlPage(int page) throws InterruptedException {
        String listUrl = String.format(COLLECTION_URL, page);
        log.info("▶ Bắt đầu crawl trang {}: {}", page, listUrl);

        List<String> productUrls = getProductUrlsFromListPage(listUrl);

        if (productUrls.isEmpty()) {
            log.warn("Không tìm thấy sản phẩm nào ở trang {}", page);
            return 0;
        }

        log.info("  Tìm thấy {} sản phẩm - crawl chi tiết với {} luồng", productUrls.size(), THREAD_COUNT);

        ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);
        List<Future<Boolean>> futures = new ArrayList<>();

        for (String url : productUrls) {
            List<Category> random3Categories = getRandomCategories();
            futures.add(executor.submit(() -> crawlProductDetail(url, random3Categories)));
        }

        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.MINUTES);

        long saved = futures.stream().filter(f -> {
            try { return f.get(); } catch (Exception e) { return false; }
        }).count();

        log.info("✔ Trang {}: lưu thành công {}/{} sản phẩm", page, saved, productUrls.size());
        return (int) saved;
    }

    // ==================== LẤY URL TỪ TRANG DANH SÁCH ====================

    private List<String> getProductUrlsFromListPage(String listUrl) {
        List<String> urls = new ArrayList<>();
        try {
            Document doc = Jsoup.connect(listUrl)
                    .userAgent(USER_AGENT)
                    .timeout(TIMEOUT_MS)
                    .get();
            Element element = doc.getElementById("pd_collection");
            Element listProduct = element.getElementsByClass("product-list").get(0);
            Elements elements = listProduct.getElementsByClass("item_product");
            for(Element e : elements){
                String link = BASE_URL + e.getElementsByTag("a").get(0).attr("href");
                log.info("lấy được link sau: {}", link);
                urls.add(link);
            }
            log.info("  Đã lấy được {} URL sản phẩm từ trang danh sách", urls.size());

        } catch (IOException e) {
            log.error("Lỗi khi lấy danh sách sản phẩm: {}", e.getMessage());
        }
        return urls;
    }

    // ==================== CRAWL CHI TIẾT SẢN PHẨM ====================

    public boolean crawlProductDetail(String productUrl, List<Category> random3Categories) {
        try {
            String slug = extractSlugFromUrl(productUrl);

            if (productRepository.existsBySlug(slug)) {
                log.debug("  ⏭ Bỏ qua (đã tồn tại): {}", slug);
                return false;
            }

            log.info("  🔍 Đang crawl chi tiết: {}", productUrl);

            Document doc = Jsoup.connect(productUrl)
                    .userAgent(USER_AGENT)
                    .timeout(TIMEOUT_MS)
                    .get();

            Product product = new Product();

            // 1. Tên sản phẩm
            String name = getText(doc, "h1.product-title, h1.product-name, .product__title, h1");
            if (name.isBlank()) name = doc.title().replace(" - Minh Long Book", "").trim();
            product.setName(name);

            // 2. Slug và Code
            product.setSlug(slug);

            // 3. GIẢI MÃ THÔNG TIN CHI TIẾT (QUAN TRỌNG NHẤT)
            // Dựa vào cấu trúc thực tế từ URL bạn cung cấp
            extractDetailsFromProductPage(doc, product);

            // 4. Giá sản phẩm
            String currentPriceText = getText(doc, ".product-price .price, .current-price, span.price");
            String oldPriceText = getText(doc, ".compare-price, .old-price, s.price");

            double price = parsePrice(currentPriceText);
            double oldPrice = parsePrice(oldPriceText);

            product.setPrice(price > 0 ? price : (oldPrice > 0 ? oldPrice : 10000));
            product.setOlePrice(oldPrice > 0 && oldPrice > price ? oldPrice : null);

            // 5. Ảnh chính
            String mainImage = doc.getElementsByClass("product-image-feature").get(0).attr("src");
            product.setImage(mainImage);

            // 6. Mô tả
            String description = getHtml(doc, ".product-description, .rte, .tab-content");
            product.setDescription(description);
            product.setShortDescription(truncate(Jsoup.parse(description).text(), 300));

            // 7. Meta
            product.setMetaTitle(name);
            String metaDesc = doc.select("meta[name=description]").attr("content");
            product.setMetaDescription(truncate(metaDesc, 2000));

            // 8. Mặc định
            product.setStock(100L);
            product.setSold(0L);
            product.setActive(true);
            product.setWeight(0.5F);

            // 9. Lưu sản phẩm
            Product saved = productRepository.save(product);
            log.info("  ✓ Đã lưu: {} [{}]", name, product.getCode());

            // 10. Lưu ảnh phụ
            saveAllProductImages(doc, saved, mainImage);


            if (random3Categories != null && !random3Categories.isEmpty()) {
                saveProductCategories(saved, random3Categories);
            }

            return true;

        } catch (Exception e) {
            log.error("  ✘ Lỗi crawl {}: {}", productUrl, e.getMessage());
            return false;
        }
    }

    /**
     * PHƯƠNG THỨC QUAN TRỌNG NHẤT
     * Trích xuất thông tin từ trang chi tiết dựa trên cấu trúc thực tế
     * Thông tin thường nằm trong các thẻ <p> hoặc <div> sau "Mã sản phẩm"
     */
    private void extractDetailsFromProductPage(Document doc, Product product) {
        Elements element = doc.getElementsByClass("product-detail-box");
        if(element.size() > 1){
            Element e = element.get(1);
            String sku = e.getElementsByClass("sku").get(0).ownText();
            String author = e.getElementsByClass("author_product").get(0).getElementsByTag("a").get(0).text();
            String numPage = e.getElementsByClass("numbe_of_pages").get(1).text().split(":")[1].trim();
            String nhaXuatBan = e.getElementsByClass("NXB_product").get(0).getElementsByTag("span").text().split(":")[1].trim();
            String sizeProduct = e.getElementsByClass("size_product").get(0).text().split(":")[1].trim();
            String namXuatBan = e.getElementsByClass("year_product").get(0).text().split(":")[1].trim();
            String loaiBia = e.getElementsByClass("book_cover").get(0).text().split(":")[1].trim();
            product.setAuthor(author);
            product.setCode(sku);
            product.setPublishHouse(nhaXuatBan);
            product.setCoverType(loaiBia);
            product.setWeight(0.5F);
            product.setPublishYear(Integer.valueOf(namXuatBan));
            product.setSize(sizeProduct);
            product.setNumPage(Integer.valueOf(numPage));
        }

        // Log để debug
        log.info("    Thông tin chi tiết: Mã={}, Tác giả={}, NXB={}, Năm={}, Số trang={}, Kích thước={}, Khối lượng={}, Bìa={}",
                product.getCode(), product.getAuthor(), product.getPublishHouse(),
                product.getPublishYear(), product.getNumPage(), product.getSize(),
                product.getWeight(), product.getCoverType());
    }


    private void saveAllProductImages(Document doc, Product product, String mainImage) {
        Set<String> addedImages = new HashSet<>();
        Element element = doc.getElementById("thumb_img");
        Elements imgs = element.getElementsByTag("img");
        for (Element img : imgs) {
            String imgUrl =img.attr("src");
            ProductImage productImage = new ProductImage();
            productImage.setLinkImage(imgUrl);
            productImage.setProduct(product);
            productImageRepository.save(productImage);
            addedImages.add(imgUrl);
        }

        log.info("    Đã lưu {} ảnh cho sản phẩm", addedImages.size());
    }

    // ==================== UTILITY ====================

    private String getText(Document doc, String cssSelector) {
        Element el = doc.selectFirst(cssSelector);
        return el != null ? el.text().trim() : "";
    }

    private String getHtml(Document doc, String cssSelector) {
        Element el = doc.selectFirst(cssSelector);
        return el != null ? el.html() : "";
    }

    private double parsePrice(String priceText) {
        if (priceText == null || priceText.isBlank()) return 0;
        String cleaned = priceText.replaceAll("[^0-9,.]", "").replace(",", "");
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String extractSlugFromUrl(String url) {
        String slug = url.replaceAll(".*/products/", "").replaceAll("\\.html$", "").replaceAll("/$", "");
        return slug.isBlank() ? UUID.randomUUID().toString() : slug;
    }

    private String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}