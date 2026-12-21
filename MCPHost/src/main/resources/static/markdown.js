// Markdown subset used in wiki answers.
function renderMarkdown(source, target) {
  const text = source
    .replace(/\\\r?\n/g, '\n')
    .replace(/\\([#*`\[\]_-])/g, '$1');

  function articleLink(id, label) {
    const a = document.createElement('a');
    a.href = '/api/wiki/articles/' + encodeURIComponent(id) + '/download';
    a.download = id + '.md';
    inline(label, a);
    return a;
  }

  function inline(value, parent) {
    const tokens = /(\[([^\]\n]+)\]\(([^)\s]+)\)|\*\*([^*\n]+)\*\*|`([^`\n]+)`|\*([^*\n]+)\*)/g;
    let end = 0;
    for (const match of value.matchAll(tokens)) {
      parent.append(document.createTextNode(value.slice(end, match.index)));
      if (match[2]) {
        const id = match[3].match(/^\/api\/wiki\/articles\/([a-z0-9]+(?:-[a-z0-9]+)*)\/download$/);
        parent.append(id ? articleLink(id[1], match[2]) : document.createTextNode(match[2]));
      } else {
        const element = document.createElement(match[4] ? 'strong' : match[5] ? 'code' : 'em');
        if (match[5]) element.textContent = match[5];
        else inline(match[4] || match[6], element);
        parent.append(element);
      }
      end = match.index + match[0].length;
    }
    parent.append(document.createTextNode(value.slice(end)));
  }

  function cells(line) {
    let value = line.trim();
    if (value.startsWith('|')) value = value.slice(1);
    if (value.endsWith('|') && !value.endsWith('\\|')) value = value.slice(0, -1);
    const result = [];
    let cell = '';
    let inCode = false;
    for (let i = 0; i < value.length; i++) {
      if (value[i] === '\\' && value[i + 1] === '|') {
        cell += '|';
        i++;
      } else if (value[i] === '`') {
        inCode = !inCode;
        cell += value[i];
      } else if (value[i] === '|' && !inCode) {
        result.push(cell.trim());
        cell = '';
      } else cell += value[i];
    }
    result.push(cell.trim());
    return result;
  }

  function tableAlignment(line) {
    if (!line || !line.includes('|')) return null;
    const parts = cells(line);
    if (!parts.every(part => /^:?-{3,}:?$/.test(part))) return null;
    return parts.map(part => part.startsWith(':') && part.endsWith(':') ? 'center'
      : part.endsWith(':') ? 'right' : 'left');
  }

  function appendTable(header, alignments, rows) {
    const wrapper = document.createElement('div');
    wrapper.className = 'table-scroll';
    const table = document.createElement('table');
    const head = table.createTHead().insertRow();
    header.forEach((value, i) => {
      const th = document.createElement('th');
      th.scope = 'col';
      th.style.textAlign = alignments[i];
      inline(value, th);
      head.append(th);
    });
    const body = table.createTBody();
    for (const row of rows) {
      const tr = body.insertRow();
      header.forEach((_, i) => {
        const td = tr.insertCell();
        td.style.textAlign = alignments[i];
        inline(row[i] || '', td);
      });
    }
    wrapper.append(table);
    target.append(wrapper);
  }

  let list = null;
  let code = null;
  let codeLines = [];
  const lines = text.split(/\r?\n/);
  for (let index = 0; index < lines.length; index++) {
    const line = lines[index];
    if (/^\s*```/.test(line)) {
      if (code) {
        code.textContent = codeLines.join('\n');
        code = null;
        codeLines = [];
      } else {
        const pre = document.createElement('pre');
        code = document.createElement('code');
        pre.append(code);
        target.append(pre);
      }
      list = null;
      continue;
    }
    if (code) { codeLines.push(line); continue; }
    const alignment = tableAlignment(lines[index + 1]);
    if (line.includes('|') && alignment && cells(line).length === alignment.length) {
      const header = cells(line);
      const rows = [];
      index++;
      while (index + 1 < lines.length && lines[index + 1].trim() && lines[index + 1].includes('|')) {
        rows.push(cells(lines[++index]));
      }
      list = null;
      appendTable(header, alignment, rows);
      continue;
    }
    const heading = line.match(/^(#{1,6})\s+(.+)$/);
    const item = line.match(/^\s*(?:([-*])|(\d+)\.)\s+(.+)$/);
    if (heading) {
      list = null;
      const el = document.createElement('h' + heading[1].length);
      const legacy = heading[2].match(/^(.*?)\s*\(ID:\s*`?([a-z0-9]+(?:-[a-z0-9]+)*)`?\s*\)\s*$/i);
      if (legacy) {
        const title = legacy[1].replace(/^Статья:\s*/i, '').replace(/^\*\*|\*\*$/g, '').trim();
        el.append(articleLink(legacy[2], title));
      } else inline(heading[2], el);
      target.append(el);
    } else if (item) {
      const tag = item[2] ? 'OL' : 'UL';
      if (!list || list.tagName !== tag) {
        list = document.createElement(tag.toLowerCase());
        target.append(list);
      }
      const li = document.createElement('li');
      inline(item[3], li);
      list.append(li);
    } else if (/^\s*(---+|\*\*\*+)\s*$/.test(line)) {
      list = null;
      target.append(document.createElement('hr'));
    } else if (line.trim()) {
      list = null;
      const p = document.createElement('p');
      inline(line, p);
      target.append(p);
    } else list = null;
  }
  if (code) code.textContent = codeLines.join('\n');
}
