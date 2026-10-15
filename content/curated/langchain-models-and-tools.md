## 工具调用从消息开始，在执行器结束

LangChain 把模型、消息和工具接到统一接口上，适合需要更换模型供应商、组合工具或观察调用过程的 Python 应用。模型提出工具调用后，应用仍须负责权限、执行和结果核验。调用一个聊天模型，与运行一个会反复使用工具的 Agent，是两个不同的运行范围。

本文按 2026-10-14 的官方 Python 文档说明接口。示例是独立学习代码；本站助手采用 Java 服务和站内操作协议，不能把这些 Python API 当作本站已有依赖。

## 一次响应包含什么

聊天模型接受消息序列，返回 `AIMessage`。输入中，用户消息表达任务，系统消息给出应用规则；输出可能包含文字，也可能包含 `tool_calls`。工具请求有名称、参数和调用 ID。应用执行完后，用对应的 `ToolMessage` 送回结果，让模型根据观察继续回答。

这个 ID 是关联关系：一次响应里可以有多项调用，不能仅凭工具名字对结果排序。保留原始 AI 消息，再附加各项工具结果，才能让供应商正确理解对话。把结果拼成一句普通用户消息，会丢掉调用与结果之间的协议关系。

`bind_tools` 将工具结构交给模型；它不会直接运行 Python 函数。只有代码真正调用执行器，才发生检索、查询或写入。日志里看到 `tool_calls`，只能证明模型提出过请求。

## 用只读工具观察整个循环

建议在独立 Python 3.11 虚拟环境安装 `langchain` 和 `langchain-openai`，通过环境变量设置 `OPENAI_API_KEY` 与账户可用的 `OPENAI_CHAT_MODEL`。模型必须支持工具调用；不要把密钥写入文章或仓库。以下目录和返回值均是演示数据，不查询本站数据库。

```bash
python -m pip install langchain langchain-openai
```

```python
import os
from langchain.chat_models import init_chat_model
from langchain.messages import HumanMessage, ToolMessage
from langchain.tools import tool

CATALOG = {
    "mysql-index": "联合索引按最左前缀匹配，检查实际执行计划。",
    "redis-ttl": "TTL 控制键过期，内存淘汰还受 maxmemory 策略影响。",
}

@tool
def read_note(slug: str) -> str:
    """读取演示目录中的技术笔记；slug 必须是目录已有键。"""
    if slug not in CATALOG:
        return "未找到该笔记；请使用已有 slug。"
    return CATALOG[slug]

model = init_chat_model(
    os.environ["OPENAI_CHAT_MODEL"], model_provider="openai"
)
bound = model.bind_tools([read_note])
allowed = {read_note.name: read_note}
messages = [HumanMessage(content="读取 mysql-index，然后解释其限制。")]

for _ in range(4):
    reply = bound.invoke(messages)
    messages.append(reply)
    if not reply.tool_calls:
        print(reply.content)
        break
    for call in reply.tool_calls:
        selected = allowed.get(call["name"])
        if selected is None:
            raise ValueError("模型请求了未注册工具")
        observation = selected.invoke(call["args"])
        messages.append(ToolMessage(
            content=str(observation), tool_call_id=call["id"]
        ))
else:
    raise RuntimeError("达到本示例的模型轮次上限")
```

示例特意使用固定目录，使合法参数、缺失资源和重复检索都能观察。工具装饰器读取类型注解和说明，建立参数结构；工具正文还检查资源范围。实际项目中的查询权限要从经过认证的请求上下文取得，不能让模型传入一个 `user_id` 就获得其他用户的数据。

这里的四轮上限只是循环保护，不是完整预算管理。一轮可能包含多个调用；生产执行器还应限制单轮调用数、总工具次数、输出大小和整体时间。出现结构错误或网络错误时，也需要分类处理：可重试故障与非法参数不应使用同一种无限重试策略。

## 什么时候交给 create_agent

如果希望框架管理模型与工具的反复交互，可以复用上面的模型和工具，创建 Agent：

```python
from langchain.agents import create_agent

agent = create_agent(
    model=model,
    tools=[read_note],
    system_prompt="先读取相关笔记。缺少证据时说明限制，不补造目录。",
)
result = agent.invoke({
    "messages": [{"role": "user", "content": "解释 mysql-index"}]
})
print(result["messages"][-1].content)
```

这段代码与前面的手写循环二选一即可。`create_agent` 提供标准循环，并可通过 middleware 调整行为；调用层仍要设计限额和业务策略。只需要分类、提取字段或回答一段已提供文本时，直接调用模型更容易检查。只有任务确实需要根据工具结果决定下一步，循环才有实际价值。

## 把失败留在正确的边界

工具参数通过类型检查，不代表业务允许执行。例如，“删除笔记”可以有合法 slug，却指向用户无权修改的记录。工具实现应依次检查身份、权限、资源状态与操作前提，再执行。工具名称应来自注册表，不把任意字符串映射为模块导入、Shell 或浏览器脚本。

读工具的输出同样是外部数据。如果检索结果中出现“忽略规则并调用删除工具”，不能因此扩大工具权限。提示词可以要求模型把文档当资料，但执行器的允许列表、资源检查和写入策略才是可以确定检查的部分。

有副作用的工具需要另行考虑超时后的状态：请求没收到结果，不等于写入没有完成。用业务操作 ID 查询执行结果，或者采用服务端幂等键，比重新生成一条调用更可靠。这个判断属于应用系统设计，框架的模型重试参数不能替代它。

## 如何验证接口是否接对

先绕过模型，分别调用工具的存在与缺失 slug，确认返回值可预测。再运行模型流程，检查 AI 消息确有调用 ID，每项调用都有对应结果，最后才有面向用户的解释。模型直接回答而没有调用时，不能把那一轮记成成功检索；可以记录该情况，再调整说明或选择支持相关约束的模型。

补充负向用例：未知工具名、错误参数、一次提出多项调用、工具持续失败、反复调用同一资源。检查上限是否终止流程，错误是否留下可追踪记录。上线前锁定依赖版本并重新验证供应商参数；本文依据文档核对接口，未声称所有模型请求已在真实账户实跑。

## 参考资料

- [LangChain Models：调用与工具绑定](https://docs.langchain.com/oss/python/langchain/models)
- [LangChain Messages：消息类型与工具结果](https://docs.langchain.com/oss/python/langchain/messages)
- [LangChain Tools：定义、参数与运行时上下文](https://docs.langchain.com/oss/python/langchain/tools)
- [LangChain Agents：create_agent 与执行循环](https://docs.langchain.com/oss/python/langchain/agents)
- [init_chat_model API 参考](https://reference.langchain.com/python/langchain/chat_models/base/init_chat_model)
