package dev.island.ai;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Server-owned public facts; never populated from visitor-supplied page text. */
public final class SiteKnowledge {
    private SiteKnowledge() {}
    public static final Set<String> PAGES = Set.of("/", "/articles", "/atlas", "/roundtable", "/projects", "/notes", "/about");
    public static final Map<String, Set<String>> PROJECTS = Map.of("blog", Set.of("details"), "lamar-pet", Set.of("details", "source", "download"), "dsh-island-theme", Set.of("details", "source", "download"), "atlas", Set.of("details"));
    public record Source(String slug, String title, String excerpt, String path) {}
    public static List<Source> sources() {
        return List.of(
            new Source("site-assistant", "孤岛助手", "我是孤岛的站内助手，提供站内内容问答和访客页面操作。可以搜索与阅读文章、查看项目和岛图、切换主题、定位文章小节、查看评论和预填评论。发布评论、复制、外部链接和下载需要访客确认；不能管理后台、操作任意网站或接管访客电脑。", "/"),
            new Source("site-home", "孤岛首页", "孤岛是 lamar 的个人技术博客。首页提供精选文章、文章搜索、项目和作者介绍入口。可以切换浅色或深色主题。", "/"),
            new Source("site-articles", "文章列表", "文章列表支持关键词、分类、标签筛选和分页。公开目录只包含已发布文章。阅读页有正文目录、评论和相关文章。助手可预填评论预览，必须由访客确认后才发布。", "/articles"),
            new Source("site-atlas", "岛图", "岛图把已发布文章按分类放到小岛地貌。前端在林间，后端聚成村落，数据沉在矿洞，运维停靠码头。点击标记可阅读文章，昼夜跟随主题。文章较多时只展示代表地标；助手可以选择指定已发布文章。", "/atlas"),
            new Source("site-projects", "项目与小游戏", """
                个人博客：Vue、Spring Boot、MyBatis-Plus；当前源码使用 PostgreSQL/ParadeDB、pg_search 全文检索、pgvector 向量检索，Redis 缓存，MinIO 图片。公开构建记录 /articles/building-my-island，未提供公开源码或下载。
                本版本站内助手借鉴 LangGraph 思想，使用 Java 实现图式工作流，没有引入 LangChain 或 LangGraph 官方框架。支持单步操作回传、检查点、对话历史摘录和混合检索问答，可查看后台执行记录。原生工具调用是可配置能力，不代表线上一定开启；本资料不代替运行环境探测。
                Lamar Pet：Windows x64 桌面像素猫，Rust、GPUI。支持键鼠互动、专注计时、休息提醒和每日统计，数据保存在本机。Windows 数据目录 %LOCALAPPDATA%/cn.lamarlog.lamar-pet.sprite，专注数据文件 focus.json 和本地备份 focus.json.bak。左键拖动宠物，右键打开面板，支持桌面倒计时和设置中的本地备份、打开数据文件夹。双击 EXE 运行，Apache-2.0。
                固定源码 https://github.com/lamar666666/lamar-pet；固定下载 https://github.com/lamar666666/lamar-pet/releases/latest/download/lamar-pet.exe。
                ISLAND Harness 主题：把本站岛系配色移植到 DeepSeek Harness 桌面端的工作台主题插件，暖纸底色配苔绿点缀，浅色/深色双模式，统一会话、工作区、模型选择与权限状态的视觉细节；含约 3 秒浮岛启动片头、三款动画工作台皮肤与推理等级滑块，MIT 许可。通过 dsh CLI 安装 .tgz 包：dsh plugin --profile desktop add <tgz路径>。
                固定源码 https://github.com/lamar666666/dsh-island-theme；固定下载 https://github.com/lamar666666/dsh-island-theme/releases/download/v1.0.0/dsh-island-theme-1.0.0.tgz。
                岛图：Canvas、Vue，桌面与移动端。详情 /atlas，无公开源码和下载入口。
                别惹这群鸭：入口 /games/duck/，点一只鸭，规划两次转向，把短叫声接成长连锁。
                小幽灵花园：入口 /games/garden/，采花、绕行花坛，躲开重走自己路线的影子。每采十朵花三选一强化，三轮通关后有无尽模式。助手仅打开游戏入口，不自动玩游戏。
                """, "/projects"),
            new Source("site-roundtable", "圆桌讨论", "圆桌页面提供多模型讨论入口。助手可打开该页面，不会替访客发送讨论消息。", "/roundtable"),
            new Source("site-notes", "随记", "随记页展示分类为「生活随记」的已发布文章，内容是工作与日常记录。具体随记事实须以提供的文章正文为准。", "/notes"),
            new Source("site-about", "关于 lamar", "lamar 是全栈开发者，后端使用 Java、Spring Boot、MySQL 和 Redis，前端使用 Vue 和 TypeScript，使用 Docker 部署。最近主要方向是 AI 应用开发，把大模型接进真实产品；博客记录项目实现、故障排查和部署。GitHub https://github.com/lamar666666。", "/about")
        );
    }
    public static String prompt() {
        StringBuilder text = new StringBuilder("\n公开站点事实（只依据以下原文，不得编造未提供的正文、按键或操作成功；链接使用所给路径）：\n");
        for (Source source : sources()) text.append("### ").append(source.title()).append(" ").append(source.path()).append("\n").append(source.excerpt()).append("\n");
        return text.toString();
    }
    public static boolean asksAssistantIdentity(String question) {
        return question.matches("(?s).*(?:介绍.{0,4}你自己|你是谁|你是什么助手|你.{0,4}(?:能|可以).{0,4}(?:做什么|干什么|帮我)|你.{0,3}(?:有什么|有哪些|支持什么).{0,3}(?:功能|能力)|助手.{0,3}(?:功能|能力)).*")
            &&!question.matches("(?s).*(?:原理|源码|实现|架构|技术栈|为什么|怎么|如何|搜索|打开|切换|发布|下载).*" );
    }
}
