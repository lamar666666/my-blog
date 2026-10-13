package dev.island;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:tagblog;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","app.admin.password=test-password","app.minio.username=test","app.minio.password=testpassword","app.cache-enabled=false"})
@AutoConfigureMockMvc
class ArticleTagApiTest {
    @Autowired MockMvc mvc;
    @Autowired ArticleMapper mapper;
    Article add(String slug,String tags,boolean published) {
        Article a=new Article();a.slug=slug;a.title=slug;a.excerpt="tag test";a.content="body";a.category="tagcategory";a.tags=tags;a.cover="";a.published=published;a.featured=false;
        a.createdAt=a.updatedAt=a.publishedAt=java.time.LocalDateTime.now();mapper.insert(a);return a;
    }
    @Test void exactTagsAndPublishedFilteringPrecedePagination() throws Exception {
        Article a=add("tag-a","Other, UniqueTag",true),b=add("tag-b","UniqueTag，Java",true),c=add("tag-c","UniqueTagExtra",true),d=add("tag-d","DraftTag,UniqueTag",false);
        try {
            mvc.perform(get("/api/articles").param("category","tagcategory").param("tag","UniqueTag").param("size","1").param("page","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].slug").value("tag-a"));
            mvc.perform(get("/api/articles").param("category","tagcategory").param("tag","NoTag"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
            mvc.perform(get("/api/tags")).andExpect(status().isOk())
                .andExpect(jsonPath("$",org.hamcrest.Matchers.hasItem("UniqueTag"))).andExpect(jsonPath("$",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("DraftTag"))));
        } finally {for(Article item:java.util.List.of(a,b,c,d))mapper.deleteById(item.id);}
    }
}
