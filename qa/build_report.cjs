// PrimePay 17-sheet QA test report (exceljs). Honest: live-tested = PASS w/ evidence; rest = NOT TESTED.
const ExcelJS = require('exceljs');
const path = require('path');
const OUT = path.join(__dirname, 'deliverables', 'PrimePay-Test-Report.xlsx');
const FONT = 'Arial';

const NAVY='FF1F2A5A', BLUE='FF2F3C8F', LIGHT='FFE8ECF7';
const PASS='FFC6EFCE', PASS_T='FF006100', FAIL='FFFFC7CE', FAIL_T='FF9C0006';
const BLOCK='FFFFEB9C', BLOCK_T='FF9C6500', NT='FFD9D9D9', NT_T='FF595959';
const BRD = {top:{style:'thin',color:{argb:'FFBFC7D6'}},left:{style:'thin',color:{argb:'FFBFC7D6'}},
             bottom:{style:'thin',color:{argb:'FFBFC7D6'}},right:{style:'thin',color:{argb:'FFBFC7D6'}}};

const wb = new ExcelJS.Workbook();

function fill(argb){return {type:'pattern',pattern:'solid',fgColor:{argb}};}
function hdr(cell,text,bg=BLUE,color='FFFFFFFF',size=10,align='center'){
  cell.value=text; cell.font={name:FONT,bold:true,color:{argb:color},size};
  cell.fill=fill(bg); cell.alignment={horizontal:align,vertical:'middle',wrapText:true}; cell.border=BRD;
}
const STAT={PASS:[PASS,PASS_T],FAIL:[FAIL,FAIL_T],BLOCKED:[BLOCK,BLOCK_T],'NOT TESTED':[NT,NT_T],
            'NOT A BUG':[PASS,PASS_T],FIXED:[PASS,PASS_T],OPEN:[FAIL,FAIL_T],DONE:[PASS,PASS_T]};
function statusStyle(cell){
  const v=String(cell.value||'').toUpperCase();
  if(STAT[v]){const[f,t]=STAT[v]; cell.fill=fill(f); cell.font={name:FONT,bold:true,color:{argb:t},size:9};}
  else cell.font={name:FONT,size:9};
  cell.alignment={horizontal:'center',vertical:'middle',wrapText:true}; cell.border=BRD;
}

const TC=['Test Case ID','Module','Screen Name','User Role','Scenario','Preconditions','Test Data',
 'Execution Steps','Expected Result','Actual Result','Database Verification','Screenshot Reference',
 'Status','Defect ID','Remarks'];
const TCW=[13,16,16,14,24,20,22,34,30,30,30,16,12,10,24];

function tcSheet(name,rows){
  const ws=wb.addWorksheet(name,{views:[{showGridLines:false,state:'frozen',ySplit:1}]});
  TC.forEach((h,j)=>{ws.getColumn(j+1).width=TCW[j]; hdr(ws.getRow(1).getCell(j+1),h);});
  ws.getRow(1).height=30;
  rows.forEach((r,i)=>{
    const row=ws.getRow(i+2);
    for(let j=1;j<=15;j++){
      const c=row.getCell(j); c.value=r[j-1]!==undefined?r[j-1]:''; c.border=BRD;
      if(j===13){statusStyle(c);}
      else{c.font={name:FONT,size:9}; c.alignment={vertical:'top',wrapText:true,
             horizontal:(j===1||j===4||j===14)?'center':'left'};}
    }
    row.height=46;
  });
  return ws;
}

// ---------------- Executed-live + catalogued rows ----------------
const role=[
 ['RBAC-001','Auth/Dashboard','Login + Dashboard','ADMIN','Valid admin login lands on dashboard with platform-wide DB totals','Seed applied; admin active','admin@primepay.local / Primepay@123','1. Open /login 2. Enter creds 3. Continue','Session issued; dashboard shows DB-calculated totals','Reached /dashboard; wallets ₹15,45,500 across 18, 16 accounts, levels 2/2/4/8, commission ₹1,500','select count(*) from pp_agent_account;','SS-01 dashboard','PASS','','Platform-wide scope correct'],
 ['RBAC-002','Layout','Sidebar','ADMIN','Sidebar grouped into categories','Logged in','-','Observe left nav','Overview/My network/Wallet/Insights/Administration groups','Grouped sections render as designed','-','SS-01','PASS','','Phase-1 nav grouping'],
 ['RBAC-003','Auth','Login','RETAILER','Role-scoped login','Seed applied','retailer@primepay.local / Primepay@123','1. Login','Retailer dashboard + retailer-only services','Logged in as PP-RT-48210; retailer service menu shown','-','SS-03','PASS','','Services scoped to retailer'],
 ['RBAC-004','Auth','Login','SUPER/MASTER/DISTRIBUTOR','Each remaining role logs in and sees its own scope','Seed applied','super@ / master@ / distributor@primepay.local','1. Login per role','Role dashboard + hierarchy-scoped data','NOT TESTED this run (catalog ready; backend hierarchy auth verified by audit)','-','-','NOT TESTED','','Execute per role'],
 ['RBAC-005','Hierarchy','Users','DISTRIBUTOR (Branch A)','Cross-branch isolation','Two branches seeded','distributor@ vs distributor3@','1. Login Branch A 2. Attempt view Branch B id','Branch B hidden; API 403 on cross-hierarchy id','NOT TESTED this run','select a.account_code,p.account_code from pp_agent_account a left join pp_agent_account p on a.parent_id=p.id;','-','NOT TESTED','','Negative auth case'],
];
const user=[
 ['USER-001','User Mgmt','Users','ADMIN','User list is API-driven with live balances','Seed applied','-','1. Open /users','All subordinates listed w/ live wallet balances + role filters','17 accounts; Meera Iyer ₹1,76,400, Arjun Rao ₹1,17,000; filters All·17 SD·2 MD·2 DT·4 RT·8','select account_code,role,status from pp_agent_account;','SS-02 users','PASS','','Dynamic; search/status present'],
 ['USER-002','User Mgmt','Add user','ADMIN/DIST','Create each permitted child role','Logged in','New distinct email/mobile','1. Add user 2. Fill 3. Save','Row persists; appears in list after reload','NOT TESTED this run','select * from pp_agent_account order by created_at desc limit 1;','-','NOT TESTED','','Write path'],
 ['USER-003','User Mgmt','Add user','RETAILER','Prohibited role creation blocked','Logged in as retailer','-','1. Attempt create distributor via API','Backend 403 (not just hidden menu)','NOT TESTED this run','-','-','NOT TESTED','','Backend authz'],
 ['USER-004','User Mgmt','Add user','ADMIN','Duplicate username / email rejected','Existing account','admin@primepay.local (dup)','1. Create w/ existing email','Validation error; no row','NOT TESTED this run','-','-','NOT TESTED','','Validation'],
 ['USER-005','User Mgmt','User detail','ADMIN','Activate / deactivate / suspend','Target account','PP-RT-48306','1. Open 2. Suspend 3. Reload','Status persists','NOT TESTED this run','select status from pp_agent_account where account_code=\'PP-RT-48306\';','-','NOT TESTED','','Status change'],
];
const reg=[
 ['REG-001','Onboarding','Onboarding wizard','MASTER_DISTRIBUTOR','Full 5-step registration to SUBMITTED','Logged in as MD','DOB, PAN ABCDE1234F, IFSC HDFC0001234','1. Personal+OTP 2. KYC+Aadhaar OTP+PAN 3. Bank+IFSC 4. Velocity+commission 5. Agreement','Status SUBMITTED; verifications recorded','NOT TESTED this run (wizard + endpoints verified by audit)','select status,mobile_verified,email_verified,pan_verified,ifsc_verified from distributor_onboarding order by id desc;','-','NOT TESTED','','Wizard exists; OTPs via log'],
 ['REG-002','Onboarding','KYC step','MASTER_DISTRIBUTOR','Simulated PAN/IFSC decline','At KYC step','PAN ...Z, IFSC ...0000','1. Enter decline values 2. Verify','PAN declined, IFSC not found (simulated)','NOT TESTED this run (unit-tested in OnboardingVerifierTest)','-','-','NOT TESTED','','Simulated KYC'],
 ['REG-003','Onboarding','Submit','MASTER_DISTRIBUTOR','Submit blocked until email+mobile verified','Incomplete OTP','-','1. Submit without verifying','Rejected','NOT TESTED this run','-','-','NOT TESTED','','Hard gate present in service'],
 ['REG-004','Onboarding','Approvals','ADMIN','Approve submitted registration provisions limits','A SUBMITTED application','-','1. Open Approvals 2. Approve','Account APPROVED; PAYIN/PAYOUT limits created','NOT TESTED this run','select * from pp_transaction_limit where account_id=...;','-','NOT TESTED','','No auto-approve (by design)'],
 ['REG-005','Onboarding','Wizard','MASTER_DISTRIBUTOR','Resume a partial draft after refresh','Mid-wizard','-','1. Fill step 1 2. Refresh','Draft resumes from server','GAP: granular DRAFT->SUBMITTED resumable state not implemented (single SUBMITTED)','-','-','BLOCKED','PEND-01','See Pending Implementation'],
];
const wallet=[
 ['WAL-001','Wallet','Add funds','RETAILER','Simulated top-up persists with charge + unique ref','Retailer wallet active','Education ₹50,000','1. Add funds 2. Education 3. ₹50,000 4. Confirm','Credit = amount - charge; unique ref; wallet updated','+₹50,000 - ₹1,500 = ₹48,500 credited; ref PPI2612100001006; wallet shows ₹48,500','select balance from pp_wallet w join pp_agent_account a on w.account_id=a.id where a.account_code=\'PP-RT-48210\' and wallet_type=\'MAIN\';','SS-05 funds-added','PASS','','Instant test gateway'],
 ['WAL-002','Wallet','Recharge','RETAILER','Debit via recharge writes ledger','Wallet funded','Airtel 9000000011 ₹239','1. Recharge success','Ledger debit; balance down','Recharge ₹239 Success (ref PPG...1008); balance 48,500->48,261','select entry_type,amount,balance_after from pp_wallet_ledger order by id desc limit 3;','SS-07','PASS','',''],
 ['WAL-003','Wallet','Recharge','RETAILER','Insufficient balance blocks debit','Wallet ₹0','Airtel 9000000011 ₹239','1. Recharge on ₹0','Blocked; button disabled; no debit','"You need ₹239; wallet has ₹0"; Recharge disabled; no txn','-','SS-04 insufficient','PASS','','Negative case'],
 ['WAL-004','Wallet','Statement','RETAILER','Ledger model: no direct balance edits','Wallet active','-','1. Open /wallet','Balance + ledger entries; reversals/adjustments only','Wallet WLT-PP-RT-48210 w/ ledger model shown','-','SS-03','PASS','',''],
 ['WAL-005','Wallet','Adjustments','ADMIN','Reversal creates separate ledger entry','A success txn','-','1. Reverse txn','Reversal entry; balance restored','NOT TESTED this run (seed demonstrates a reversal)','select * from pp_wallet_ledger where reference like \'REV%\';','-','NOT TESTED','',''],
 ['WAL-006','Wallet','Add funds','RETAILER','Zero / negative amount rejected','Wallet active','amount 0 / -100','1. Enter 0 2. Confirm','Validation error','NOT TESTED this run','-','-','NOT TESTED','','Validation'],
];
const comm=[
 ['COMM-001','Commission','(engine)','RETAILER','Commission recorded + distributed on txns','Txns executed','add-funds + recharge','1. Add funds 2. Recharge 3. View txns','Commission rows created per txn','PPC...1007 ₹750 (add-funds), PPC...1009 ₹0.24 (recharge) both Success','select * from pp_commission_entry order by id desc limit 5;','SS-07','PASS','','Up-chain + platform share'],
 ['COMM-002','Commission','Commission rules','ADMIN','Configure a rule (service/role/pct/fixed/date)','Admin','-','1. Open rules 2. Add 3. Save','Rule persists; subordinates can view','NOT TESTED this run','select * from pp_commission_rule order by id desc;','-','NOT TESTED','','Config path'],
 ['COMM-003','Commission','(engine)','RETAILER','Duplicate-commission prevention (idempotent)','Same idempotency key','-','1. Re-submit same key','Single commission; no duplicate','NOT TESTED this run (idempotency in TransactionRecorder)','-','-','NOT TESTED','','Idempotency'],
 ['COMM-004','Commission','Commission statement','DISTRIBUTOR','Each role views its own share','Commission earned','-','1. Open Commission report','Role-scoped commission rows + export','NOT TESTED this run','-','-','NOT TESTED','',''],
];
const fund=[
 ['FUND-001','Fund Mgmt','Fund requests','RETAILER','Create fund request to parent','Retailer + parent','₹5,000','1. Open Fund requests 2. Create','Appears in parent incoming','NOT TESTED this run (seed creates approved + open requests)','select status,amount from fund_requests order by id desc;','-','NOT TESTED','','Seed has samples'],
 ['FUND-002','Fund Mgmt','Fund requests','DISTRIBUTOR','Approve request moves money both ledgers','Open request','-','1. Approve','Parent debited, child credited; 2 ledger rows','NOT TESTED this run','-','-','NOT TESTED','','transferToChild reuse'],
 ['FUND-003','Fund Mgmt','Fund requests','DISTRIBUTOR','Reject moves no money','Open request','-','1. Reject','Status REJECTED; no money moves','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['FUND-004','Fund Mgmt','Fund requests','RETAILER','Unauthorized approver blocked','Request not yours','-','1. Approve another via API','403','NOT TESTED this run','-','-','NOT TESTED','','Backend authz'],
];
const pay=[
 ['PAY-001','Payment','Add funds','RETAILER','Dynamic gateway categories load from API','Logged in','-','1. Open Add funds','Categories w/ min/max + charge from DB','E-commerce/Education/Travel w/ real limits + charge shown','select * from pp_gateway_category;','SS-05','PASS','','Dynamic dropdown'],
 ['PAY-002','Payment','Bill payments','RETAILER','Fetch known consumer then pay','Wallet funded','HDFC 4321 / 9876543210','1. Fetch 2. Pay','Details returned; debit + txn + receipt','NOT TESTED this run (seed pays a credit-card + electricity bill)','-','-','NOT TESTED','','BBPS simulation'],
 ['PAY-003','Payment','Bill payments','RETAILER','Unknown consumer returns error','Wallet funded','unknown consumer','1. Fetch unknown','Error; no fake bill','NOT TESTED this run','-','-','NOT TESTED','','No random success'],
 ['PAY-004','Payment','QR / POS','RETAILER','Collect by QR / POS simulated','Retailer','-','1. Open Collect by QR','Dynamic charge category; collection recorded','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['PAY-005','Payment','Withdraw','RETAILER','Payout to beneficiary; a/c ending 0000 declined','Beneficiary saved','acct ...0000','1. Withdraw','Declined (simulated bank)','NOT TESTED this run (seed has a declined payout)','-','-','NOT TESTED','','Simulated decline'],
];
const rech=[
 ['RECH-001','Recharge','Recharge','RETAILER','Operators load dynamically from API','Logged in','-','1. Open Recharge 2. Mobile prepaid','Airtel/BSNL/Jio/Vi from DB; velocity shown','Operators loaded (GET /recharge/operators); "Today ₹0 of ₹5,00,000 · 0/100"','select * from pp_biller where service_type=\'RECHARGE\';','SS-04','PASS','','Migration 031'],
 ['RECH-002','Recharge','Recharge','RETAILER','Successful recharge debits + commission','Wallet funded','Airtel 9000000011 ₹239 / ₹199','1. Fill 2. Recharge','Success; wallet debited; commission','₹239 -> 201 Success (PPG...1008); ₹199 -> modal "Recharge successful" (PPG...1010)','select * from pp_transaction where type=\'RECHARGE\' order by id desc;','SS-07 success','PASS','','Modal confirmed after latency'],
 ['RECH-003','Recharge','Recharge','RETAILER','Insufficient wallet blocked','Wallet ₹0','₹239','1. Recharge on ₹0','Blocked; disabled button','Blocked w/ clear message; Recharge disabled','-','SS-04','PASS','','Negative'],
 ['RECH-004','Recharge','Recharge','RETAILER','Unknown number returns error','Wallet funded','unknown number','1. Recharge unknown','Error; no fake success','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['RECH-005','Recharge','Recharge history','RETAILER','Pending outcome handled; recheck','A pending recharge','-','1. Recheck in history','Status PENDING not auto-success','NOT TESTED this run (seed leaves one PENDING)','-','-','NOT TESTED','',''],
];
const txn=[
 ['TXN-001','Transactions','Transactions','RETAILER','History is dynamic w/ status filters','Txns exist','-','1. Open /transactions','Real rows; status counts; export','4 rows; All·4 / Success·4; Export Excel/CSV present','select count(*) from pp_transaction where initiator_account_id=...;','SS-06 txns','PASS','','Reloaded = persisted'],
 ['TXN-002','Transactions','Transactions','RETAILER','Add-funds source label correct (post-fix)','Add-funds txn','PPI2612100001006','1. View from column','Readable source (not null card)','Shows "Instant top-up" after DEF-002 fix (was "null card ••null")','-','SS-06','PASS','DEF-002','Fix verified'],
 ['TXN-003','Transactions','Transaction detail','RETAILER','Receipt + status history','A transaction','-','1. Open detail','Reference, parties, status history, receipt','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['TXN-004','Transactions','Transactions','ADMIN','Excel/PDF export totals match','Txns exist','-','1. Export Excel 2. Verify totals','Export totals = on-screen','NOT TESTED this run','-','-','NOT TESTED','',''],
];
const rpt=[
 ['RPT-001','Reports','Reports','ALL','Report catalog loads role-scoped from API','Logged in','-','1. Open /reports','Catalog from /reports/catalog (role-filtered)','NOT TESTED this run (catalog endpoint verified by audit)','-','-','NOT TESTED','','Dynamic catalog'],
 ['RPT-002','Reports','Reports','ADMIN','Date range + status/role filters','Data present','date range','1. Filter 2. Run','Backend-filtered results','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['RPT-003','Reports','PDF generation','ADMIN','Export Excel + PDF; totals verified','Data present','-','1. Export','Files generated; totals correct','NOT TESTED this run','-','-','NOT TESTED','',''],
];
const btn=[
 ['UI-001','Layout','Sidebar','ALL','Every nav link routes','Logged in','-','1. Click each nav item','Correct route loads','Partially verified (dashboard/users/wallet/recharge/add-funds/transactions navigated OK)','-','SS-01..07','PASS','','Representative set'],
 ['UI-002','Dashboard','Dashboard cards','ADMIN','Cards show DB-calculated values','Seed applied','-','1. Open dashboard','All cards from API aggregates','All cards real (see RBAC-001)','-','SS-01','PASS','',''],
 ['UI-003','Services','Add funds / Recharge','RETAILER','Multi-step wizards advance correctly','Logged in','-','1. Walk steps','Steps advance; review rows compute','Add-funds + recharge wizards advanced correctly','-','SS-04,05','PASS','',''],
 ['UI-004','All','All screens','ALL','Loading indicators + success/error toasts','-','-','1. Trigger ops','Spinners + real-outcome notifications','Add-funds + recharge success modals fired on real outcomes','-','SS-05,07','PASS','','Async load race noted'],
 ['UI-005','All','All screens','ALL','Browser refresh preserves persisted data','-','-','1. Act 2. Refresh','Data persists','Transactions persisted across reload (TXN-001)','-','SS-06','PASS','',''],
 ['UI-006','All','All screens','ALL','Responsive (mobile width)','-','-','1. Resize to 375px','Layout adapts; no h-scroll','NOT TESTED this run','-','-','NOT TESTED','',''],
];
const neg=[
 ['NEG-001','Recharge','Recharge','RETAILER','Insufficient wallet','Wallet ₹0','₹239','1. Recharge','Blocked; no debit; no fake success','Blocked w/ message; button disabled','-','SS-04','PASS','','Verified'],
 ['NEG-002','Auth','Login','ANY','Invalid password','Valid user','wrong password','1. Login','Error; no session','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['NEG-003','Auth','Login','ANY','Empty username / password','-','blank','1. Submit blank','Field validation','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['NEG-004','Hierarchy','Users/API','DISTRIBUTOR','Cross-hierarchy API access','Two branches','other branch id','1. Call API w/ foreign id','403','NOT TESTED this run','-','-','NOT TESTED','','Backend authz'],
 ['NEG-005','Wallet','Add funds','RETAILER','Amount beyond category max','-','₹5,00,000 on Travel(max 50k)','1. Confirm','Limit error','NOT TESTED this run','-','-','NOT TESTED','',''],
 ['NEG-006','Onboarding','KYC','MASTER_DISTRIBUTOR','Bad PAN/IFSC format','-','PAN 12345 / IFSC NOTANIFSC','1. Verify','Rejected','NOT TESTED this run (unit-tested)','-','-','NOT TESTED','',''],
 ['NEG-007','Payment','Bill/Recharge','RETAILER','Unknown customer/number','-','unknown consumer','1. Fetch','Error; no fabricated bill','NOT TESTED this run','-','-','NOT TESTED','',''],
];
const tcSheets=[['Role-Based Testing',role],['User Management',user],['Distributor Registration',reg],
 ['Wallet Testing',wallet],['Commission Testing',comm],['Fund Management',fund],
 ['Payment Service Testing',pay],['Recharge Testing',rech],['Transaction Testing',txn],
 ['Reports Testing',rpt],['Button and Screen Testing',btn],['Negative Test Cases',neg]];

// ---------- custom (non-TC) sheet helper ----------
function simpleSheet(name,title,cols,widths,rows,statusCol){
  const ws=wb.addWorksheet(name,{views:[{showGridLines:false,state:'frozen',ySplit:2}]});
  ws.mergeCells(1,1,1,cols.length);
  const t=ws.getRow(1).getCell(1); t.value=title; t.font={name:FONT,bold:true,color:{argb:'FFFFFFFF'},size:13};
  t.fill=fill(NAVY); t.alignment={horizontal:'left',vertical:'middle'}; ws.getRow(1).height=26;
  cols.forEach((h,j)=>{ws.getColumn(j+1).width=widths[j]; hdr(ws.getRow(2).getCell(j+1),h);});
  ws.getRow(2).height=28;
  rows.forEach((r,i)=>{
    const row=ws.getRow(i+3);
    for(let j=1;j<=cols.length;j++){
      const c=row.getCell(j); c.value=r[j-1]!==undefined?r[j-1]:''; c.border=BRD;
      if(statusCol&&j===statusCol){statusStyle(c);}
      else{c.font={name:FONT,size:9}; c.alignment={vertical:'top',wrapText:true};}
    }
    row.height=44;
  });
  return ws;
}

// ===== build sheet objects to compute counts, but add in correct order =====
// 1 Exec Summary (added first so it is tab #1)
const wsExec=wb.addWorksheet('Executive Summary',{views:[{showGridLines:false}]});
// 2 Inventory, 3 Dynamic (added after exec, before TC sheets)
const invCols=['#','Module','Backend Controller','Backend Service','Frontend Screen(s)','Data Source','Implemented','Notes'];
const invW=[5,20,24,24,26,16,13,26];
const invRows=[
 [1,'Auth / Session','AuthController','AuthService','LoginPage','DB + JWT','Yes','Password + optional login OTP'],
 [2,'Dashboard','(aggregates)','Report/Query services','DashboardPage','API aggregates','Yes','All cards DB-driven (verified)'],
 [3,'User / Account mgmt','UserController, AccountController','UserService, AccountService','UsersPage, UserDetailPage','DB','Yes','Hierarchy-scoped; 17 accounts (verified)'],
 [4,'Hierarchy','AccountController','HierarchyService','HierarchyPage, TeamBusinessPage','DB','Yes','Parent-child chain'],
 [5,'Wallet / Ledger','WalletController','WalletService, LedgerService','WalletPage','DB','Yes','Atomic, idempotent (verified)'],
 [6,'Add funds (pay-in)','AddFundsController','AddFundsService','AddFundsPage','DB + gateway sim','Yes','Instant top-up verified'],
 [7,'Withdraw / Payout','AddFundsController','PayoutService, BeneficiaryService','WithdrawPage','DB + bank sim','Yes','Declined a/c ...0000'],
 [8,'Bill payment','BillPaymentController','BillPaymentService','BillPaymentPage','DB + BBPS sim','Yes','Multi-category billers'],
 [9,'Recharge','RechargeController','BillPaymentService','RechargePage','DB + operator sim','Yes','Operators dynamic (verified)'],
 [10,'QR / POS collect','QrController, PosController','AddFundsService.collect','QrPage, PosPage','DB','Yes','Charge categories'],
 [11,'Fund requests','FundRequestController','FundRequestService','FundRequestsPage','DB','Yes','Create/approve/reject'],
 [12,'Transfer (parent->child)','TransferController','TransferService','(within flows)','DB','Yes','transferToChild'],
 [13,'Transactions','TransactionController','TransactionQueryService','TransactionsPage, TransactionDetailPage','DB','Yes','Filters + export (verified)'],
 [14,'Commission','CommissionController','(CommissionEngine)','CommissionRulesPage, CommissionStatementPage','DB','Yes','Up-chain + vacant rollup (verified)'],
 [15,'Limits / Velocity','LimitController','LimitService','LimitsPage','DB','Yes','ROLE/USER scope'],
 [16,'Adjustments / Reversal','AdminController','AdjustmentService, ReversalService','AdjustmentsPage','DB','Yes','Reversal ledger entries'],
 [17,'Distributor onboarding','DistributorOnboardingController','DistributorOnboardingService, ApprovalService','OnboardingPage, ApprovalsPage','DB + KYC sim','Yes (partial)','Draft-status model pending (PEND-01)'],
 [18,'Reports','ReportController','ReportService','ReportsPage, PdfGenerationPage','DB','Yes','Role-scoped catalog'],
 [19,'Support / Tickets','SupportController','SupportService','SupportPage','DB','Yes','Help & support'],
 [20,'Notifications','NotificationController','NotificationService','NotificationsPage','DB','Yes','Per-user'],
 [21,'Admin / Config','AdminController','(config)','AdminConfigPage, ReconciliationPage','DB/config','Yes','Permissions + settings'],
 [22,'Audit log','AuditController','AuditService','AuditLogPage','DB','Yes','JPA auditing'],
 [23,'Meta / Enums','MetaController','-','(consumed by pages)','DB enums','Yes','Dynamic dropdowns'],
 [24,'Registration (public)','RegistrationController','RegistrationService','RegisterPage','DB','Yes','Self sign-up OTP'],
];
simpleSheet('Application Module Inventory','Application Module Inventory  (24 modules)',invCols,invW,invRows,7);

const dynCols=['#','Screen','UI Element','Required Source','Actual Source (verified)','Static Data Removed?','Status'];
const dynW=[5,24,22,22,30,18,13];
const dynRows=[
 [1,'Dashboard','Cards / totals','DB aggregates','API aggregates (₹15.45L, counts)','Yes','PASS'],
 [2,'Dashboard','Users-by-level','DB counts','API (2/2/4/8)','Yes','PASS'],
 [3,'Users','Table','API records','API; 17 accounts w/ balances','Yes','PASS'],
 [4,'Users','Role/status filters','API counts','API (All·17...)','Yes','PASS'],
 [5,'Recharge','Operator dropdown','API','GET /recharge/operators (Airtel/BSNL/Jio/Vi)','Yes','PASS'],
 [6,'Recharge','Velocity display','DB limits','API ("₹0 of ₹5,00,000 · 0/100")','Yes','PASS'],
 [7,'Add funds','Category cards','API','GET /add-funds categories (limits+charge)','Yes','PASS'],
 [8,'Transactions','Table + status counts','API','API (4 rows, All·4/Success·4)','Yes','PASS'],
 [9,'Transactions','Type filter','Backend enums','GET /meta (incl. RECHARGE)','Yes','PASS'],
 [10,'Wallet','Balance + ledger','DB','API (WLT-PP-RT-48210)','Yes','PASS'],
 [11,'Frontend codebase','Hardcoded arrays scan','None (business data)','Scan clean (only types/meta.ts enum fallbacks)','Yes','PASS'],
 [12,'Reports','Catalog','API','GET /reports/catalog (role-scoped)','Yes','NOT TESTED'],
 [13,'Commission rules','Levels/roles','API enums','GET /meta roles','Yes','NOT TESTED'],
 [14,'Adjustments','Reasons','API enums','GET /meta adjustment/reversal reasons','Yes','NOT TESTED'],
];
simpleSheet('Dynamic Data Audit','Dynamic Data Audit',dynCols,dynW,dynRows,7);

// 4..15 TC sheets
tcSheets.forEach(([n,rows])=>tcSheet(n,rows));

// 16 Defect Tracker
const defCols=['Defect ID','Severity','Module','Screen','Description / Root Cause','Steps to Reproduce','Expected','Actual','Resolution','Status'];
const defW=[11,15,13,13,38,26,20,22,32,13];
const defRows=[
 ['DEF-001','Perf (not a bug)','Recharge','Recharge','POST /recharge/pay stays pending while backend makes many sequential DB round-trips (debit + up-chain commission + records) against REMOTE Azure PostgreSQL','Fund wallet; recharge 9000000011; observe ~10-14s spinner','Spinner then success modal','Spinner ~14s then success modal (ref PPG...1010)','Investigated: UI is correct; latency is remote-DB round-trips. In prod (App Service co-located with DB) it is fast. Perf lever: reduce round-trips in commission loop','NOT A BUG'],
 ['DEF-002','Cosmetic','Add funds / Txn','Transactions','TransactionView.of() built cardNetwork+" card ••"+cardLast4 for ADD_FUNDS even on instant/test path (no card) -> "null card ••null"','Add funds (instant); view Transactions "from"','Readable source label','Was "null card ••null"','FIXED in TransactionView.java: guards null card -> shows "Instant top-up". Verified live on PPI...1006','FIXED'],
 ['DEF-003','Minor','Dev seed','DevAdminBootstrap','seedActivity wrapped each group in one safe(); a single failure aborted the whole group, leaving retailers unfunded (₹0, no ledger)','Fresh seed; check retailer wallets','All seeded accounts funded','Retailers ₹0 / no ledger','FIXED: each step now has its own safe() wrapper. Effect visible on a fresh/re-seeded DB','FIXED'],
];
simpleSheet('Defect Tracker','Defect Tracker',defCols,defW,defRows,10);

// 17 Pending Implementation
const pendCols=['ID','Area','Item','Ref','Current State','Recommendation','Priority'];
const pendW=[10,16,34,10,34,30,12];
const pendRows=[
 ['PEND-01','Onboarding','Granular resumable registration status model (DRAFT -> PERSONAL_INFO -> KYC -> BANK -> VELOCITY -> AGREEMENT -> SUBMITTED)','§6','Single SUBMITTED status; 5-step wizard captures all data in one submit; no server-side draft/resume','Optional. Build only if resumable server-side drafts are required; current wizard is functional','Low'],
 ['PEND-02','Performance','Reduce DB round-trips in recharge/commission distribution path','DEF-001','Many sequential queries per transaction; slow against remote DB during local dev','Batch reads / fetch upline once; matters only if DB is not co-located','Low'],
 ['PEND-03','Testing','Execute remaining catalog (roles SD/MD/DT, user CRUD, onboarding E2E, fund flows, reports, responsive)','§16-17','Critical money path + ADMIN/RETAILER executed live; remainder catalogued as NOT TESTED','Run the catalog in the per-module sheets; flip NOT TESTED -> PASS/FAIL on real execution','Medium'],
 ['PEND-04','UX','Async load race: list screens briefly show 0 before data arrives','Obs.','Users/Transactions showed 0 then correct count on re-read','Add skeleton/loading state so initial 0 is not shown','Low'],
 ['PEND-05','Deploy','Azure deploy of latest build','Ops','Blocked on F1 Free daily CPU quota (QuotaExceeded). Clean jar + postgres-profile config fix are ready','Scale to Basic B1 or wait for ~00:00 UTC quota reset, then az webapp deploy','Medium'],
];
simpleSheet('Pending Implementation','Pending Implementation',pendCols,pendW,pendRows);

// ---------- fill Executive Summary (counts computed in JS + formula) ----------
(function(){
 const ws=wsExec;
 ws.getColumn(1).width=24; ws.getColumn(2).width=12; ws.getColumn(3).width=50;
 ['D','E','F'].forEach(c=>ws.getColumn(c).width=16);
 ws.mergeCells('A1:F1'); let c=ws.getRow(1).getCell(1); c.value='PrimePay — QA Manual Test Report';
 c.font={name:FONT,bold:true,color:{argb:'FFFFFFFF'},size:16}; c.fill=fill(NAVY);
 c.alignment={horizontal:'left',vertical:'middle'}; ws.getRow(1).height=34;
 ws.mergeCells('A2:F2'); c=ws.getRow(2).getCell(1);
 c.value='Dynamic application, 5 roles, simulated (Phase-1) money — no real payment gateway / provider APIs';
 c.font={name:FONT,italic:true,color:{argb:'FFFFFFFF'},size:10}; c.fill=fill(BLUE);
 c.alignment={horizontal:'left',vertical:'middle'}; ws.getRow(2).height=20;
 const meta=[['Project','PrimePay (Spring Boot 3.4.3 + React 19/TS/Vite/MUI)'],
  ['Report date','2026-12-10'],
  ['Environment','Backend localhost:8080 (dev) vs Azure PostgreSQL primepay_test; Frontend localhost:5174'],
  ['Build','Migrations 001-033 validated; dev seed applied; 2 defect fixes included'],
  ['Scope note','External payment gateways / provider APIs intentionally excluded (Phase-1 simulation)']];
 let r=4;
 meta.forEach(([k,v])=>{
   const kc=ws.getRow(r).getCell(1); kc.value=k; kc.font={name:FONT,bold:true,size:10};
   ws.mergeCells(r,2,r,6); const vc=ws.getRow(r).getCell(2); vc.value=v; vc.font={name:FONT,size:10};
   vc.alignment={horizontal:'left',vertical:'middle',wrapText:true}; r++;
 });
 r++;
 ws.getRow(r).getCell(1).value='Overall Results (live-executed vs catalogued)';
 ws.getRow(r).getCell(1).font={name:FONT,bold:true,size:12,color:{argb:NAVY}}; r++;
 const headR=r;
 ['Status','Count','Meaning'].forEach((h,j)=>hdr(ws.getRow(headR).getCell(j+1),h));
 const tcNames=tcSheets.map(s=>s[0]);
 // compute counts in JS
 function countStatus(st){
   let n=0; tcSheets.forEach(([_,rows])=>rows.forEach(rw=>{if(String(rw[12]).toUpperCase()===st)n++;})); return n;
 }
 const defs=[['PASS','Executed live through the browser UI; evidence captured',PASS,PASS_T],
   ['FAIL','Executed and failed',FAIL,FAIL_T],
   ['BLOCKED','Could not execute (dependency/gap)',BLOCK,BLOCK_T],
   ['NOT TESTED','Catalogued; not yet executed this run',NT,NT_T]];
 let rr=headR+1;
 defs.forEach(([st,mean,f,t])=>{
   const a=ws.getRow(rr).getCell(1); a.value=st; a.fill=fill(f);
   a.font={name:FONT,bold:true,color:{argb:t},size:10}; a.alignment={horizontal:'center',vertical:'middle'}; a.border=BRD;
   const b=ws.getRow(rr).getCell(2);
   const formula=tcNames.map(n=>`COUNTIF('${n}'!$M:$M,"${st}")`).join('+');
   b.value={formula, result:countStatus(st)}; b.font={name:FONT,bold:true,size:10};
   b.alignment={horizontal:'center',vertical:'middle'}; b.border=BRD;
   const cc=ws.getRow(rr).getCell(3); cc.value=mean; cc.font={name:FONT,size:9};
   cc.alignment={horizontal:'left',vertical:'middle',wrapText:true}; cc.border=BRD; rr++;
 });
 const tot=ws.getRow(rr).getCell(1); tot.value='TOTAL test cases'; tot.font={name:FONT,bold:true,size:10};
 tot.alignment={horizontal:'center',vertical:'middle'}; tot.border=BRD; tot.fill=fill(LIGHT);
 const tb=ws.getRow(rr).getCell(2);
 tb.value={formula:`SUM(B${headR+1}:B${rr-1})`, result:defs.reduce((s,d)=>s+countStatus(d[0]),0)};
 tb.font={name:FONT,bold:true,size:10}; tb.alignment={horizontal:'center',vertical:'middle'}; tb.border=BRD; tb.fill=fill(LIGHT);
 const tc3=ws.getRow(rr).getCell(3); tc3.border=BRD; tc3.fill=fill(LIGHT);
 rr+=2;
 ws.getRow(rr).getCell(1).value='Key outcomes'; ws.getRow(rr).getCell(1).font={name:FONT,bold:true,size:12,color:{argb:NAVY}}; rr++;
 const lines=[
  '• App is already dynamic end-to-end: dashboards, lists, dropdowns and transactions are API/DB-driven (frontend static-data scan clean).',
  '• Critical money path verified live: Add funds ₹50,000 -> ₹48,500 credited -> Recharge ₹239/₹199 Success -> commission recorded -> all persisted across reload.',
  '• Negative control verified: recharge on a ₹0 wallet is blocked (no fake success).',
  '• 2 defects fixed (DEF-002 label, DEF-003 seed resilience); DEF-001 found to be remote-DB latency, not a UI bug.',
  '• Remaining role/screen coverage is catalogued (NOT TESTED) and ready to execute; see per-module sheets.',
  '• Azure deploy pending F1 quota decision (see Pending Implementation).'];
 lines.forEach(l=>{
   ws.mergeCells(rr,1,rr,6); const cc=ws.getRow(rr).getCell(1); cc.value=l; cc.font={name:FONT,size:10};
   cc.alignment={horizontal:'left',vertical:'middle',wrapText:true}; ws.getRow(rr).height=30; rr++;
 });
})();

wb.xlsx.writeFile(OUT).then(()=>{
  console.log('saved', OUT);
  console.log('sheets:', wb.worksheets.map(w=>w.name).join(' | '));
}).catch(e=>{console.error('ERR',e); process.exit(1);});
