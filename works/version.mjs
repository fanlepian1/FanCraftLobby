import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';

const gradle=readFileSync(new URL('../build.gradle.kts',import.meta.url),'utf8');
export const version=gradle.match(/^version = "(\d+\.\d+\.\d+)"\r?$/m)?.[1];
if(!version) throw new Error('Expected a numeric release version in build.gradle.kts');
if(process.argv[1]===fileURLToPath(import.meta.url)) console.log(version);
