## 让模型提议操作，让程序决定能否执行

用户输入“打开 MySQL 的文章，定位到联合索引”，模型可以把自然语言转换成计划，但不应直接生成 JavaScript 在页面中运行。

本站使用结构化指令描述操作：

```json
{
  "actions": [
    {"type": "open_article", "slug": "reading-mysql-explain"},
    {"type": "locate_heading", "text": "联合索引"}
  ],
  "message": "打开文章并定位到联合索引小节。"
}
```

这套接口是站内操作协议。它与模型供应商的原生工具调用接口不同：模型返回 JSON 计划，服务端验证后交给前端执行，不包含无限循环的自主任务调度。

## 合法 JSON 只是第一层检查

下面的内容可以被 JSON 解析器读取，但并不代表应该执行：

```json
{"type":"open_article","slug":"../../admin","script":"alert(1)"}
```

至少需要检查结构、允许的操作类型、字段集合、值的类型及长度。JSON Schema 中，`properties` 用于声明属性；必填字段需要 `required`，禁止额外字段则需要 `additionalProperties: false`。它们承担不同职责。[JSON Schema 文档](https://json-schema.org/understanding-json-schema/reference/object)给出了具体说明。

以打开文章为例，一个结构校验规则可以写成：

```json
{
  "type": "object",
  "properties": {
    "type": {"const":"open_article"},
    "slug": {"type":"string","pattern":"^[a-zA-Z0-9-]{1,160}$"}
  },
  "required": ["type","slug"],
  "additionalProperties": false
}
```

这是规则示例，本站后端目前用 Java 显式检查字段和参数，并未接入 JSON Schema 校验库。即使结构满足规则，仍需查询该 slug 是否对应已发布文章。

## 校验整个计划，再执行第一步

只检查当前指令会留下一个问题：前两步已经执行，第三步才发现是未知命令。对于短计划，可以先完整校验，再开始执行。

本站对计划限制步数，后端检查文章是否存在及发布状态；前端再次校验参数，只调用已经实现的站内操作。页面操作与普通问答有独立入口，避免一句讨论性的“这个按钮怎么做”触发真实导航。

固定站内页面使用允许列表；文章使用已发布目录。不要让模型提供任意地址、选择器、代码或后台接口，再由前端“尽量执行”。

## 检查操作前提，也检查结果

“定位小节”需要明确当前文章。计划中先打开 A 再定位标题，意味着标题属于 A，而不是暂停后用户正在阅读的任何文章。

执行时可以按以下顺序处理：

```text
检查任务仍有效
→ 检查目标文章可访问
→ 完成路由跳转
→ 等待对应文章正文加载
→ 检查文章身份
→ 匹配唯一标题
→ 滚动定位
```

只有一个部分匹配时可以定位；多个标题都包含同一词时，应提示目标不明确。标题不存在、路由改变或加载超时，都要显示失败，而不是把“发出了滚动指令”当作完成。

## 接管、继续与停止

用户在助手面板之外点击、输入或滚动时，正在执行的任务暂停。暂停不是隐藏按钮：还要取消当前请求，阻止后续操作。

每次任务保留一个版本号。旧请求返回时，只有版本号仍匹配且未取消，才能继续处理。继续任务时重新检查页面；已完成的路由跳转不重复执行，尚未完成的步骤必须验证其目标仍然有效。

例如，助手已打开 A，用户暂停后手动进入 B，再点击继续。若下一步原本要定位 A 的标题，程序应停止并说明页面变化，不能在 B 中寻找同名标题。

## 提示词不能代替权限检查

文章、网页或用户消息可能包含诱导模型改变任务的文字。给提示词加一句“不要越权”有帮助，但不是权限机制。[OWASP 的提示注入防护建议](https://cheatsheetseries.owasp.org/cheatsheets/LLM_Prompt_Injection_Prevention_Cheat_Sheet.html)强调多层防护，包括区分数据与指令、验证工具调用以及限制权限。

对于博客阅读助手，程序执行范围保持在公开阅读操作内。即使模型返回删除文章、修改账户或调用未知地址的计划，服务端和前端都应拒绝。

未来若加入写入功能，需要另外设计用户身份、目标权限、变更预览、确认及审计。不能只是在现有枚举里增加一个 `delete` 就认为完成了安全设计。

## 应该测试哪些失败情况

- 有效操作后跟随未知操作：整个计划拒绝执行。
- 目标文章是草稿或已撤回：不能打开。
- 停止后规划响应才返回：不执行迟到结果。
- 暂停后换了一篇文章：不在新文章中定位旧目标。
- 同名标题有多个：要求更明确的目标。
- 请求超时、路由失败：显示原因，并保留可用的停止入口。

这些检查验证的是实际行为，比测试模型能否返回一个示例 JSON 更有价值。

## 延伸阅读

- [本站 AI 助手：页面操作与手动接管](/articles/building-ai-assistant)
- [JSON Schema：Object](https://json-schema.org/understanding-json-schema/reference/object)
- [OWASP：LLM Prompt Injection Prevention](https://cheatsheetseries.owasp.org/cheatsheets/LLM_Prompt_Injection_Prevention_Cheat_Sheet.html)
