#!/usr/bin/env node
import { readFileSync } from 'node:fs';

const args = process.argv.slice(2);
let text = args.length > 0 ? args.join(' ') : '';

if (!text && !process.stdin.isTTY) {
    try {
        text = readFileSync(0, 'utf8');
    } catch {
        text = '';
    }
}

if (!text) {
    console.error('no input text');
    process.exit(2);
}

const cjk = (text.match(/[一-鿿㐀-䶿]/g) || []).length;
const words = (text.match(/\S+/g) || []).length;
const result = {
    chars: [...text].length,
    chars_no_space: [...text.replace(/\s/g, '')].length,
    words,
    lines: text.split('\n').length,
    cjk_chars: cjk,
};

for (const [key, value] of Object.entries(result)) {
    console.log(`${key}: ${value}`);
}
