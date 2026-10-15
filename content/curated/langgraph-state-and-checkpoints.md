## 把执行进度建模为状态

LangGraph 适合需要分支、重复步骤、暂停恢复或保存中间结果的流程。`StateGraph` 描述节点和路径，节点读取状态并返回局部更新，checkpointer 保存线程的执行快照。它能把“当前做到哪一步”变成可检查的数据，但不会自动管理业务权限，也不会替外部系统保证写入只发生一次。

本文按 2026-10-14 官方 Python 文档说明。示例使用 Python 3.11 与 `langgraph`、`typing-extensions`，不需要模型密钥或数据库。本站的 Java 助手可借鉴状态建模思想；这里没有声称本站运行了 LangGraph。

## StateGraph 与 reducer 各管什么

图中的节点可以是普通函数。`StateGraph` 是构建器，连接节点后要调用 `compile()` 才得到可执行图。节点返回的字典是更新，不必返回全部状态。

默认字段采用覆盖语义。列表如果需要累计，可用 `Annotated` 指定 reducer；例如 `operator.add` 将旧列表和新列表连接。此时节点应返回新增部分。把整个旧列表一起返回，会再次累加旧内容；返回空列表也不能清空已有数据。消息字段则更适合使用官方 `add_messages`，它支持按消息 ID 更新，不能一概用普通列表相加替代。

## 一个不依赖模型的最小图

这个演示把主题规范化后生成检查项。`checks` 累计，`topic` 覆盖，方便直接观察两种更新策略。

```bash
python -m pip install langgraph typing-extensions
```

```python
from operator import add
from typing import Annotated
from typing_extensions import TypedDict
from langgraph.graph import StateGraph, START, END
from langgraph.checkpoint.memory import InMemorySaver

class State(TypedDict):
    topic: str
    checks: Annotated[list[str], add]

def normalize(state: State):
    return {"topic": state["topic"].strip().lower()}

def inspect(state: State):
    return {"checks": [f"检查 {state['topic']} 的来源与版本"]}

builder = StateGraph(State)
builder.add_node("normalize", normalize)
builder.add_node("inspect", inspect)
builder.add_edge(START, "normalize")
builder.add_edge("normalize", "inspect")
builder.add_edge("inspect", END)
saver = InMemorySaver()
graph = builder.compile(checkpointer=saver)
config = {"configurable": {"thread_id": "demo-article-1"}}

first = graph.invoke({"topic": " MySQL ", "checks": []}, config)
assert first["topic"] == "mysql"
assert len(first["checks"]) == 1
second = graph.invoke({"topic": "Redis"}, config)
assert len(second["checks"]) == 2
snapshot = graph.get_state(config)
print(snapshot.values)
print(snapshot.next)
```

第二次调用使用同一个 `thread_id`，所以在旧状态上接收新输入。它是一次新的图运行，仍会走规范化和检查节点；不能把“复用线程”理解成“恢复到已经结束的节点后面”。完成图的 `snapshot.next` 应为空。可用 `get_state_history(config)` 观察历史快照，而不是只看最终返回值。

这个例子让检查列表跨运行累积，适合演示；实际的一次性校验任务可能应创建新线程，避免上一轮检查项进入下一轮。先确定字段是任务内状态还是长期数据，再决定是否累计。

## checkpoint 保存到什么程度

checkpointer 按执行步保存状态和调度信息，配合 `thread_id` 定位线程。它不仅是聊天记录表，还包括恢复流程需要的信息。长流程中的故障恢复与人工中断依赖这些快照。

`InMemorySaver` 只保存在进程内。重启进程后数据消失；两个独立工作进程各自创建一个 saver，也不会共享线程。把它用于单元演示是合理的，把它当作多实例服务的持久存储会得到不一致行为。

线程 ID 是数据定位键，不是授权令牌。服务端应把它与认证用户、任务记录绑定，读取状态和继续任务时检查归属。不要接受客户端传入任意 ID 就返回其中的消息、文档和操作计划。同一线程出现并发请求时，还需要业务层协调请求顺序，不能假设快照存储会替应用决定哪条指令应先完成。

## 换成 PostgreSQL 时补上生命周期

官方提供 `langgraph-checkpoint-postgres`。只有已具备测试数据库时才需要试下面的片段；前面的内存图已能学习状态机制，无须为了文章另行部署服务。

```bash
python -m pip install langgraph-checkpoint-postgres "psycopg[binary,pool]"
```

复用前文 `builder`，连接字符串从环境变量读取。第一次初始化数据库需运行 `setup()` 创建必要表结构；应用长期运行时要让 saver 与连接生命周期覆盖所有图调用。

```python
import os
from langgraph.checkpoint.postgres import PostgresSaver

with PostgresSaver.from_conn_string(os.environ["LANGGRAPH_DB_URI"]) as saver:
    saver.setup()  # 首次初始化；正式应用按迁移流程管理
    persistent_graph = builder.compile(checkpointer=saver)
    result = persistent_graph.invoke(
        {"topic": "MySQL", "checks": []},
        {"configurable": {"thread_id": "demo-pg-1"}},
    )
```

不要退出 `with` 后继续使用依赖已关闭连接的图。异步服务应使用对应异步 saver 和异步生命周期。备份、连接容量、敏感字段清理及保留时间仍由运维策略决定；快照越多并不意味着记忆越好，过期文档和旧计划同样会被保存。

checkpointer 主要面向单线程的流程状态。跨线程共享的用户偏好或知识，可使用 Store 按应用命名空间存取。它与 checkpoint 职责不同，迁移状态字段时不要只凭“都能持久化”就互换。

## 验证恢复与外部事实

至少验证三件事：相同线程延续状态，新线程不继承状态，持久 saver 在新进程中仍可读取已保存快照。用内存 saver 做重启实验时，应预期历史丢失；数据库模式下则在关闭连接、重新创建 saver 后检查相同线程。

另一个重要实验是让节点先调用外部写入，再模拟异常。即使图能恢复，外部写入也可能已成功而节点结果未保存。必须用业务幂等键或外部结果查询避免重复副作用。checkpoint 不能与任意 HTTP 服务自动组成同一个事务。

本文代码用于解释字段更新和存储切换，未包含数据库重启实测、认证或多实例调度。落地时先固定包版本，给恢复行为建立可重复测试，再把图接入真实业务。

## 参考资料

- [Graph API：状态与 reducer](https://docs.langchain.com/oss/python/langgraph/graph-api)
- [StateGraph API 参考](https://reference.langchain.com/python/langgraph/graph/state/StateGraph)
- [Checkpointers：快照、线程与历史](https://docs.langchain.com/oss/python/langgraph/checkpointers)
- [Persistence：checkpointer 与 Store 的范围](https://docs.langchain.com/oss/python/langgraph/persistence)
- [Memory：PostgreSQL saver 配置](https://docs.langchain.com/oss/python/langgraph/add-memory)
- [Stores：跨线程的数据存取](https://docs.langchain.com/oss/python/langgraph/stores)
