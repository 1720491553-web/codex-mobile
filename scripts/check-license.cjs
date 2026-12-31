'use strict';
// Starting with 1.9.0 every distribution carries MITNC-1.0 and the original 1.8.0 MIT grant.
const path = require('node:path');
const fs = require('node:fs');
const {createHash} = require('node:crypto');
const pins = {
  'LICENSE': 'e0862ffc9fd3275f33fee7e617e9a0c248e6ee862834edd7d95da179466942cc',
  'licenses/v1.8.0-MIT.txt': 'de690fc6fbf82f1cbde0a9b2b6e04c6726eef7ace7d5597b8e25bbdcb5bd3dc6',
};
function check(root = path.resolve(__dirname,'..')) {
  for (const [file,expected] of Object.entries(pins)) {
    const bytes = fs.readFileSync(path.join(root,file),'utf8').replace(/\r\n/g,'\n');
    if (createHash('sha256').update(bytes).digest('hex') !== expected) throw Error('Check the MIT + NO CLAUDE and historical MIT notices in '+file);
  }
  for(const file of ['package.json','package-lock.json','relay/package.json','relay/package-lock.json','scripts/plugin.json']) {
    const d=JSON.parse(fs.readFileSync(path.join(root,file),'utf8'));
    const lic=(d.packages?.['']||d).license;
    if(lic !== (file==='scripts/plugin.json'?'LicenseRef-MITNC-1.0':'SEE LICENSE IN LICENSE')) throw Error('License mismatch in '+file);
  }
}
module.exports=check;
if(require.main===module){check();console.log('MITNC-1.0 + v1.8.0 MIT verified');}
