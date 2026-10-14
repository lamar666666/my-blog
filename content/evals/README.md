# 站内检索评测

`retrieval-cases.json` 包含 40 个手工编写、与 `content/curated/articles.json` 的真实标题/slug 对齐的问题：30 个单轮技术问题、8 个依赖上文的追问、2 个语料未覆盖的技术问题。`expectedSlugs` 是文章级标签，不是回答参考答案。两条未覆盖题也有用途：检测关键词检索是否因通用词而返回无关文章。

在仓库根目录运行（JDK 21 和 Maven）：

```powershell
./content/evals/run-retrieval-eval.ps1 -JavaHome D:/software/jdk21
```

脚本复制实际 `backend/pom.xml` 的依赖定义，使用独立 `.runtime/rag-eval/target` 编译；只运行 embedding 的指定测试，不需要 PostgreSQL、向量供应商、API key 或付费模型。报告写到 `.runtime/rag-eval-report.json`，包含每个问题的 top3、相关标签、Recall@3、截断 MRR@3 和是否返回空结果。支持在 Maven 中以 `-DevalOutput=...` 改变报告位置。

Recall@3 = 前三名中找到的相关文章数 / 标签文章总数；MRR@3 = 第一篇相关文章的排名倒数，前三名没有相关文章时为 0。未覆盖题报告 emptyResultRate，不纳入 Recall/MRR。

这套离线模式运行真实 RetrievalService 的**本地关键词 fallback**和确定性重排；BM25 mapper 被设为不可用，向量 API 未启用。8 个追问使用手工标注的 `retrievalQuery` 补齐主题，检验补齐后的检索，不检验系统自动记忆或改写能力。测试验证 fixture、权限、结果/片段边界；指标本身没有任意通过阈值，单个失败检索不会被隐藏。

初始实跑：30 单轮 Recall@3=1.0、MRR@3=0.961111；8 补齐主题后的追问均为 1.0；2 未覆盖题 emptyResultRate=0.0。后者表明通用词仍可能误召回，不能根据有命中或排名融合分数断言存在回答依据。每次运行应以新报告为准。

这些数值不是模型回答准确率，也不能代表 PostgreSQL BM25、真实 embedding、生产混合检索、自动多轮推理或引用正确率。`RetrievalFusionTest` 使用本地 HTTP 返回固定向量，仅验证融合对 BM25 数值尺度不敏感、无效维度降级和最佳片段优先；H2 mapper 测试仅验证选序和 LIMIT 语义，不验证 PG 扩展。

当前重排是有界词法证据重排，不包含外部交叉编码器或 LLM reranker。语义切片优先保留标题、小段和 900 字以内的完整代码块；超长正文按句界/换行拆分，重叠最多 60 字；超长代码按行界或硬上限拆分、不重叠。旧向量索引需要重新索引后才使用新切片。未来比较真实模型时，复用这些问题并保存实际检索 top-k，再分别人工标注片段充分性、引用正确性、无依据时的拒答和多轮主题承接；不得把本地排名指标换名为回答准确率。
