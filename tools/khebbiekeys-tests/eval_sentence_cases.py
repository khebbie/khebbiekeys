#!/usr/bin/env python3
"""Evaluates the host llama runner + prompt on data/sentence_cases.tsv."""
import os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
MODEL = os.environ.get('KHEBBIE_LLM_MODEL', '/tmp/khebbie_llm.gguf')
RUNNER = os.environ.get('KHEBBIE_LLM_RUNNER', '/tmp/khebbie-llama-host/llama_prompt_runner')

SYS = "\n".join([
 "Fix spelling mistakes and wrongly placed spaces in the user's sentence, which was typed on a phone keyboard. "
 "Detect the language of the sentence and always reply in that same language. "
 "Do not change anything else. Reply only with the corrected sentence. If nothing is wrong, or you cannot improve it, reply OK. "
 "Never reply with the sentence unchanged. "
 "If dictionary guesses are given for unknown words, use the best fitting guess.",
 "Example input: I weent to the stroe yesterday.",
 "Example output: I went to the store yesterday.",
 "Example input: Jeg ha r en kat.",
 "Example output: Jeg har en kat.",
 "Example input: I am happy today.",
 "Example output: OK"])

def build_prompt(sentence, hints=None):
    user = sentence
    if hints:
        user += "\nDictionary guesses for unknown words: " + "; ".join(f"{w} -> {', '.join(c)}" for w, c in hints.items())
    return ("<|im_start|>system\n" + SYS + "<|im_end|>\n"
            "<|im_start|>user\n" + user + "<|im_end|>\n"
            "<|im_start|>assistant\n\n\n</think>\n\n")

def norm(s):
    return re.sub(r'\s+', ' ', re.sub(r'[^\w\s]', '', s.lower(), flags=re.UNICODE)).strip()

def complete(prompt):
    p = subprocess.run([RUNNER, MODEL, '32'], input=prompt.encode(), stdout=subprocess.PIPE,
                       stderr=subprocess.DEVNULL)
    return p.stdout.decode('utf-8', 'replace')

def parse(raw):
    i = raw.rfind('</think>')
    if i >= 0: raw = raw[i+8:]
    line = raw.strip().splitlines()[0].strip() if raw.strip() else ''
    return line.strip('"\'“”` ') or None

def decide(sentence, raw):
    c = parse(raw)
    if c is None: return None
    if c.strip().rstrip('.!?').lower() == 'ok': return None
    if norm(c) == norm(sentence): return None
    return c

total = correct = 0
fails = []
with open(os.path.join(HERE, 'data', 'sentence_cases.tsv'), encoding='utf-8') as f:
    next(f)
    for line in f:
        lang, inp, exp = line.rstrip('\n').split('\t')
        out = decide(inp, complete(build_prompt(inp)))
        total += 1
        if exp == '':
            ok = out is None
        else:
            ok = out is not None and norm(out) == norm(exp)
        correct += 1 if ok else 0
        if not ok:
            fails.append((lang, inp, exp, out))
print(f'{correct}/{total} correct')
for lang, inp, exp, out in fails:
    print(f'  [{lang}] in={inp!r} exp={exp!r} got={out!r}')
