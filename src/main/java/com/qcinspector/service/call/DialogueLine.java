package com.qcinspector.service.call;

/**
 * 一条发言：说话人（标准角色 + 编号，如 营业员1 / 用户2）+ 内容（原 DialogueFileParser 内嵌类型外移）。
 */
public record DialogueLine(String speaker, String content) {
}
