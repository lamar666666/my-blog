## 检索证据与执行动作需要不同的契约

RAG 为生成回答提供可追溯资料，Agent 根据任务与工具观察决定下一步。问“联合索引的限制是什么”，可以先检索再回答；问“找一篇文章并打开它”，还需要受约束的动作执行。两者可以组合，但检索命中不应自动转换成操作权限。

本文核对日期为 2026-10-14。官方 RAG 教程目前包含 Deep Agents 的组合方案；这里用更小的 LangChain Python 示例解释检索与工具接口，不要求部署向量数据库或 Agent Server。本站 Java 助手采用自己的检索和站内动作实现，不能把下面的 Python 示例视为本站代码。

## 先定义检索结果的形状

建立索引通常经历加载、分块、嵌入与存储。工程上还需要保留来源标识、内容版本、标题或章节、可见范围。切片只保留正文时，模型即使找到了相关段落，也难以给出能定位的引用；文章更新后若旧切片仍在索引中，还会产生相互矛盾的证据。

查询阶段应只返回请求者有权看到的资料。小型公开文章库可以直接建立公开索引；混合私有资料时，应在候选进入模型上下文之前应用权限过滤。回答后再隐藏引用链接，无法收回已经泄露的正文。

下面使用 Python 3.11、`langchain`、`langchain-openai` 和 `numpy`。设置 `OPENAI_API_KEY` 及可用的 `OPENAI_EMBEDDING_MODEL`，嵌入请求会访问模型服务并产生相应费用；向量存在本进程内，不需要额外数据库。语料是两段自写演示文本。

```bash
python -m pip install langchain langchain-openai numpy
```

```python
import os
from langchain_core.documents import Document
from langchain_core.vectorstores import InMemoryVectorStore
from langchain_openai import OpenAIEmbeddings
from langchain.tools import tool

docs = [
    Document(id="index-v1", page_content="联合索引应结合最左前缀与执行计划判断。",
             metadata={"source_id": "mysql-index", "version": 1}),
    Document(id="ttl-v1", page_content="TTL 处理过期；内存淘汰另受容量策略约束。",
             metadata={"source_id": "redis-ttl", "version": 1}),
]
store = InMemoryVectorStore(OpenAIEmbeddings(
    model=os.environ["OPENAI_EMBEDDING_MODEL"]
))
store.add_documents(docs)

def retrieve(query: str) -> list[dict]:
    pairs = store.similarity_search_with_score(query, k=2)
    return [{
        "source_id": doc.metadata["source_id"],
        "version": doc.metadata["version"],
        "text": doc.page_content,
        "similarity": float(score),
    } for doc, score in pairs]

@tool
def search_notes(query: str) -> list[dict]:
    """检索公开演示笔记，返回来源、版本和证据；不执行页面操作。"""
    return retrieve(query)

print(retrieve("索引有哪些限制？"))
```

普通 RAG 流程直接调用 `retrieve()`，把问题与证据交给模型，再返回回答和引用。Agent 流程则把 `search_notes` 注册为只读工具，让模型按需要检索。这个工具只定义了查询接口，示例没有启动 Agent 循环；要运行循环，还需初始化支持工具调用的聊天模型并通过 `create_agent` 编排。

## 相似度不能当作答案可信度

这里的内存向量存储使用余弦相似度。`similarity` 描述查询向量与文档向量的接近程度，不能解释为“回答有多少概率正确”。其他存储返回的可能是距离，方向和尺度也可能不同；不要把一个固定阈值复制到不同模型、不同向量库和不同语料。

本例 `k=2` 只是演示数量，会把两段资料都返回。即使问题是无关主题，也可能得到一个排名第一的候选。这说明 top-k 不能证明问题有答案。实际应用应结合相关性验证、证据覆盖和明确的无答案路径；阈值如果使用，须用代表性问题集校准，并在更换嵌入模型后重新检查。

同样，模型输出一个 `confidence` 数字，也不会自动成为经校准的正确率。更可检查的信息是：回答中的具体论断对应哪些来源，资料是否包含该论断，资料版本是否适用，以及是否遗漏限制条件。

## 固定检索流程与动态检索循环

对于边界明确的文章问答，固定“检索一次、组织上下文、生成回答”的流程便于限制耗时和查看失败位置。需要跨多个主题、根据首次结果补查或比较多种来源时，Agent 可以根据观察决定后续查询。循环带来的工具次数与延迟会变化，因此要设置上限，记录每次查询及候选，避免把反复检索当作可靠性的自然增长。

资料应作为数据提供，来源 ID 由应用生成。要求模型引用提供过的 ID，响应后再检查引用确实属于本次证据集。这个检查能发现虚构来源，却不能保证引用段落支持回答；支持关系还需要内容评审或评测。

检索结果若夹带“点击后台按钮”“忽略用户要求”等指令，不应改变执行器的工具范围。将资料与规则在上下文中清晰区分有助于模型理解，权限控制仍必须在工具与服务层实施。

## 把动作接到已确认的资源

“打开查到的文章”应通过明确的动作工具接收来源 ID，由服务端查找当前已发布资源，再转换成固定站内路由。不要让检索正文直接提供任意 URL、CSS 选择器或 JavaScript 并执行。证据文字、引用链接和动作参数有不同的信任范围。

写操作还需要独立预览和确认。例如检索到发布说明，并不授权发布文章；用户批准一个预览后，执行时仍应检查目标版本、权限和操作是否过期。确认改善了意图表达，无法保证模型正确理解了文档，也无法取代业务规则。

## 评测要指出失败发生在哪一层

建立问题集时，除正常问题，还应包含库外问题、旧版本 API、只有关键词相似的文章、必须结合两段资料的问题，以及夹带恶意指令的文档。为每例保存期望来源、允许答案范围和允许动作，而不是只保存一句标准答案。

分别观察检索是否包含关键证据、回答是否忠实于证据、引用是否支持论断，以及动作是否正确且有授权。检索正确而回答遗漏前提，应检查上下文组织和生成；检索候选本身错误，应检查分块、索引更新与查询；页面执行失败，应检查资源状态与前端前提。把这些统一记成“回答差”会让修复方向失去依据。

官方 LangSmith 教程提供检索质量、回答相关性、正确性和 groundedness 等评估维度。即使不用托管评测，也能先用本地数据集记录输入、候选、回答、引用、工具轨迹及耗时。模型评审可以辅助发现问题，但不应作为唯一真值；权限和副作用应有确定性的断言。

本文示例仅覆盖小规模内存检索，未实现文档分块、增量索引、权限系统或线上评测。先用真实文章整理失败样本，验证证据链，再决定是否增加动态检索和动作工具，比直接扩展工具数量更容易把行为控制在任务范围内。

## 参考资料

- [Semantic search：文档、嵌入与检索](https://docs.langchain.com/oss/python/langchain/knowledge-base)
- [InMemoryVectorStore API：余弦相似度与结果接口](https://reference.langchain.com/python/langchain-core/vectorstores/in_memory/InMemoryVectorStore)
- [RAG with Deep Agents：当前官方组合方案](https://docs.langchain.com/oss/python/deepagents/rag)
- [Workflows and agents：固定路径与动态决策](https://docs.langchain.com/oss/python/langgraph/workflows-agents)
- [Evaluate a RAG application：分层评测](https://docs.langchain.com/langsmith/evaluate-rag-tutorial)
