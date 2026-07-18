from pathlib import Path
import sys
path = Path('app/src/main/java/com/transpolink/logs/MainActivity.kt')
text = path.read_text()
stack = []
extra = []
line = 1
for ch in text:
    if ch == '{':
        stack.append(line)
    elif ch == '}':
        if stack:
            stack.pop()
        else:
            extra.append(line)
    if ch == '\n':
        line += 1
print('unclosed openings:', len(stack))
if stack:
    print('last openings:', stack[-10:])
print('extra closings:', extra)

