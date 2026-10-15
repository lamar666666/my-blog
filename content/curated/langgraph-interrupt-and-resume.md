## 暂停的是流程，恢复时节点会重新执行

LangGraph 的 `interrupt()` 可以在节点内暂停，把待确认信息交给调用端；收到人工输入后，用 `Command(resume=...)` 继续同一线程。关键细节是恢复会从该节点开头重新执行，而不是让 Python 停在原来那一行继续运行。因此确认之前的代码必须允许重放。

本文按 2026-10-14 官方 Python 文档核对，使用 Python 3.11、`langgraph` 与 `typing-extensions`。示例只改变图中状态，没有真实发布或浏览器操作。本站 Java 助手的确认与页面操作协议可以参考这些原则，但不直接依赖本文的 LangGraph API。

## 一个完整的确认与恢复示例

中断需要 checkpointer 和稳定的 `thread_id`。中断载荷应使用可序列化、可展示的值；不放数据库连接、可执行函数或密钥。以下流程把文章 slug、预期版本和操作 ID 一起呈现，恢复值再由节点验证。

```bash
python -m pip install langgraph typing-extensions
```

```python
from typing_extensions import TypedDict
from langgraph.graph import StateGraph, START, END
from langgraph.checkpoint.memory import InMemorySaver
from langgraph.types import interrupt, Command

class State(TypedDict):
    slug: str
    version: int
    operation_id: str
    status: str

def review(state: State):
    decision = interrupt({
        "action": "publish_article",
        "slug": state["slug"],
        "expected_version": state["version"],
        "operation_id": state["operation_id"],
    })
    valid = (
        isinstance(decision, dict)
        and decision.get("operation_id") == state["operation_id"]
        and type(decision.get("approve")) is bool
    )
    if not valid:
        raise ValueError("确认数据无效或对应另一操作")
    return {"status": "approved" if decision["approve"] else "rejected"}

def finish(state: State):
    # 演示仅标记状态；真实发布应调用受权限与版本检查保护的服务。
    return {"status": "ready" if state["status"] == "approved" else "cancelled"}

builder = StateGraph(State)
builder.add_node("review", review)
builder.add_node("finish", finish)
builder.add_edge(START, "review")
builder.add_edge("review", "finish")
builder.add_edge("finish", END)
graph = builder.compile(checkpointer=InMemorySaver())
config = {"configurable": {"thread_id": "publish-demo-1"}}

paused = graph.invoke({
    "slug": "demo-note", "version": 3,
    "operation_id": "op-demo-1", "status": "pending",
}, config)
print(paused["__interrupt__"][0].value)

done = graph.invoke(Command(resume={
    "operation_id": "op-demo-1", "approve": False,
}), config)
assert done["status"] == "cancelled"
```

这里选择单个中断，方便理解标量恢复值与节点的关联。多项并行中断时，当前 API 也支持按 interrupt ID 映射恢复值；不能将多个确认框的答案按页面出现顺序随意回填。程序应记录每个中断的 ID、线程与操作，并验证实际仍在等待该输入。

## 为什么中断之前不能随便写入

考虑在 `interrupt()` 前发送通知：第一次运行已经发送，恢复后节点从头执行，又发送一次。如果确认框刷新或程序重试，这种问题很容易被忽略。不要用一个进程局部变量记录“发送过”，因为进程重启或多实例执行时它失效。

一种设计是将准备计划、人工审核、执行副作用分成不同节点。准备阶段只生成并保存计划；审核节点展示已保存计划；执行阶段用稳定的业务操作 ID 调用服务。拆节点能缩小重放范围，但外部服务仍须幂等：如果写入成功后进程立即崩溃，图里可能尚未保存完成结果。

操作 ID 应标识被审核的具体意图。不要在每次恢复中生成新的随机 ID，否则同一副作用看起来会像不同请求。可以在进入审核前生成一次，随计划保存；服务端以它建立唯一约束或结果记录。若远端不支持幂等，就要查询资源状态、核对请求内容，并把不确定结果交给人工处理。

## 确认有效，还要检查当前资源

人工批准表示用户接受了展示的操作，不等于参数语义安全，也不等于资源仍处于原状态。审核期间文章可能被编辑、账号权限可能变化、目标可能被删除。执行服务应重新检查权限和 `expected_version`；版本不匹配时重新生成预览，而不是继续发布修改后的内容。

确认接口还需要认证与线程归属检查。示例中的 `operation_id` 比对只能防止串用演示计划，不能替代身份校验。用户回答“确认”后，应用应将这个回答映射到已展示的不可变计划，不让模型在确认后悄悄换掉目标或追加步骤。

浏览器端也有同样的失效窗口。“在文章 A 定位标题”暂停后，用户可能已经打开 B。页面执行器要验证当前路由、任务是否取消以及目标元素是否存在；执行后报告实际结果。服务端的 checkpoint 无法证明浏览器真的完成点击，更无法保持 DOM、标签页和用户操作一直不变。

## 三个容易破坏恢复的写法

不要用广泛的 `try/except Exception` 吞掉 `interrupt()` 的内部控制异常，否则图可能把暂停当作普通失败继续走。如果必须捕获业务异常，应把中断放在捕获范围之外，或只捕获明确的业务错误。

同一节点内多个 `interrupt()` 的恢复值按执行顺序匹配。不要在恢复时根据不稳定条件增删或重排它们；循环数量依赖实时外部数据时尤其危险。将固定的审核步骤拆开，通常更容易维护。

也不要把新的输入字典当作恢复命令。继续等待中的审核应使用 `Command(resume=...)`，并复用同一线程配置；新的线程没有这份暂停上下文。内存 saver 的数据无法跨重启延续，真正的长时间审核应选择持久 saver。

## 怎样验证确认没有越界

测试应覆盖拒绝、批准、错误操作 ID 和非法值。先验证拒绝路径没有进入真实写服务，再检查批准路径只对展示的资源与版本执行。模拟恢复前资源版本变化，应该阻止操作并要求新的审核；模拟用户无权访问线程，应该在调用图之前拒绝请求。

最后在测试执行服务中记录每个操作 ID 的次数，模拟请求成功后超时，再重复继续流程，检查业务效果是否只发生一次。结果记录、错误和取消原因应可追踪。本文仅提供框架行为与流程样例，未实现完整认证、幂等服务或浏览器执行器，也未把人工确认宣传为安全保证。

## 参考资料

- [LangGraph Interrupts：恢复、重放与注意事项](https://docs.langchain.com/oss/python/langgraph/interrupts)
- [interrupt API：控制异常与恢复值](https://reference.langchain.com/python/langgraph/types/interrupt)
- [Command API：resume 与 interrupt ID 映射](https://reference.langchain.com/python/langgraph/types/Command)
- [Checkpointers：线程状态和持久恢复](https://docs.langchain.com/oss/python/langgraph/checkpointers)
- [Workflows and agents：明确步骤与动态决策](https://docs.langchain.com/oss/python/langgraph/workflows-agents)
