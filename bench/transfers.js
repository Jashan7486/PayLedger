import http from 'k6/http';
import exec from 'k6/execution';
import {check, fail} from 'k6';
const base=__ENV.BASE_URL || 'http://localhost:8080';
const json={'Content-Type':'application/json'};
export const options={
  scenarios:{payments:{executor:'shared-iterations',vus:20,iterations:200,maxDuration:'60s'}},
  thresholds:{checks:['rate==1'],http_req_failed:['rate==0'],'http_req_duration{name:transfer}':['p(95)<1000']}
};
export function setup(){
  const handle='bench-'+Date.now();
  const res=http.post(base+'/api/auth/register',JSON.stringify({handle,password:'benchmark-'+Date.now()}),{headers:json});
  if(res.status!==201)fail('Setup returned '+res.status);
  return {token:res.json('token')};
}
export default function(data){
  const key='00000000-0000-4000-8000-'+String(exec.scenario.iterationInTest).padStart(12,'0');
  const res=http.post(base+'/api/transfers',JSON.stringify({recipient:'demo-store',amount:1}),
    {headers:{...json,Authorization:'Bearer '+data.token,'Idempotency-Key':key},tags:{name:'transfer'}});
  check(res,{'posted payment':r=>r.status===200 && r.json('amount')===1});
}
export function teardown(data){
  const res=http.get(base+'/api/wallet',{headers:{Authorization:'Bearer '+data.token}});
  check(res,{'all 200 paise accounted for':r=>r.status===200 && r.json('balance')===99800});
}
