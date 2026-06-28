/**
 * 通用中文短语提取器。
 *
 * 从任意文本中提取 2-8 字连续中文片段，过滤中文语法/文档通用词。
 * 不包含任何业务词映射表，可跨系统复用。
 */

// 中文语法/文档通用词：在任何 Java 项目里都没有业务含义。
// 这些词是稳定的中文语法结构，不会随业务系统变化。
// 按长度降序排列，优先匹配长词，避免 "这个" 残留在 "这个方法" 中。
const GENERIC_TERMS = [
  // 文档占位词（长词优先）
  '业务含义待人工确认', '具体业务对象', '具体业务',
  '待人工确认', '业务含义',
  // 指代词
  '这个方法', '这个', '这种', '该方法', '该方', '该',
  // 代码结构词
  '返回类型', '返回结果', '返回值', '构造方法', '构造',
  '方法', '接口', '注解', '属性', '字段', '参数', '入参', '出参',
  '实现', '调用', '判断', '检查', '处理', '设置', '获取',
  '是否包含', '是否需要', '是否为', '是否存在', '是否',
  // 条件/逻辑词
  '当且仅当', '如果', '否则', '当',
  '例如', '比如', '说明', '描述', '备注', '注意', '参见',
  // 通用限定词
  '具体', '业务', '含义', '人工', '确认',
  '默认', '值为', '为空', '非空', '不为空',
  // 时态/程度副词
  '已经', '正在', '将要', '可以', '需要', '应该',
  // 通用动作词（太泛化，没有业务区分度）
  '操作', '执行', '运行', '完成', '结束', '开始',
  '添加', '删除', '修改', '保存', '加载', '初始化',
  // 其他通用词
  '上述', '以下', '其中', '并且', '或者', '以及'
].sort((a, b) => b.length - a.length); // 长词优先

/**
 * 从文本中移除所有通用词（作为分隔符），返回剩余文本。
 * 这样 "这个方法返回值为" 会先被切成空格，不会被当成短语提取。
 */
function stripGenericTerms(text) {
  let result = text;
  for (const term of GENERIC_TERMS) {
    // 用全局替换，注意 term 可能在文本中出现多次
    result = result.split(term).join(' ');
  }
  return result;
}

/**
 * 从任意文本中提取 2-8 字中文短语。
 * @param  {...string} texts 任意文本（javadoc、注解、源码片段等）
 * @returns {string[]} 去重后的中文短语列表
 */
function extractChineseTerms(...texts) {
  const combined = texts.filter(Boolean).join(' ');
  if (!combined) return [];
  // 先用通用词作为分隔符切割文本
  const cleaned = stripGenericTerms(combined);
  // 再提取连续中文片段，2-12 字（覆盖 "实时查询婴儿票余位" 等 9-10 字业务短语）
  const phrases = cleaned.match(/[一-龥]{2,12}/g) || [];
  const result = [];
  const seen = new Set();
  for (const phrase of phrases) {
    if (seen.has(phrase)) continue;
    seen.add(phrase);
    result.push(phrase);
  }
  return result;
}

/**
 * 从注解文本中提取所有 key="value" 形式的字符串属性。
 * 不针对特定注解，通用于任何 @Annotation(key="value", ...) 结构。
 * @param {string} annotationText 注解原始文本
 * @returns {Object} key → value 的映射
 */
function extractAnnotationProperties(annotationText) {
  if (!annotationText) return {};
  const props = {};
  const pattern = /(\w+)\s*=\s*"((?:\\.|[^"\\])*)"/g;
  let match;
  while ((match = pattern.exec(annotationText)) !== null) {
    const key = match[1];
    const value = match[2];
    if (value && value.trim()) {
      props[key] = value;
    }
  }
  return props;
}

/**
 * 从源码片段中提取所有注解的字符串属性中的中文内容。
 * 通用于 @TSPServiceInfo(description="...")、@ApiOperation(value="...") 等任何注解。
 * @param {string} sourceSnippet 源码片段
 * @returns {string[]} 中文短语列表
 */
function extractDescriptionTerms(sourceSnippet) {
  if (!sourceSnippet) return [];
  const terms = [];
  // 匹配所有 key = "value" 对
  const pattern = /\w+\s*=\s*"((?:\\.|[^"\\])*)"/g;
  let match;
  while ((match = pattern.exec(sourceSnippet)) !== null) {
    const value = match[1];
    if (value) {
      terms.push(...extractChineseTerms(value));
    }
  }
  return [...new Set(terms)];
}

module.exports = {
  extractChineseTerms,
  extractAnnotationProperties,
  extractDescriptionTerms,
  GENERIC_TERMS
};
