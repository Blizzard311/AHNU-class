"""Run locally with Playwright and Chromium. Requests are intercepted and never sent to the school."""
import json,os
from pathlib import Path
from playwright.sync_api import sync_playwright
script=(Path(__file__).resolve().parents[1]/'app/src/main/assets/collect.js').read_text(encoding="utf-8")
lesson='<div>示例课</div><div>90514180 公共基础课程</div><div>总课时(3)已安排课时(3)</div><div>授课教师：甲老师</div><div>2周 周一 第六节~第八节 赭山校区 教学楼1502 甲老师</div>'
with sync_playwright() as p:
    browser=p.chromium.launch(executable_path=os.getenv("CHROME_BIN") or None,headless=True)
    page=browser.new_page(viewport=dict(width=412,height=850),is_mobile=True,locale='zh-CN')
    page.route("**/*",lambda rt:rt.fulfill(status=200,content_type='text/html; charset=utf-8',body='<html><body></body></html>'))
    page.goto('https://jw.ahnu.edu.cn/student/test')
    def fixture(body):
        page.set_content('<!doctype html><body>'+body+'</body>')
        return page.evaluate(script)
    box='<select><option>2026-2027-1</option><option selected>2026-2027-2</option></select>'
    txt=fixture('<div>测试(123456789)</div>'+box+lesson)
    data=json.loads(txt)
    assert '123456789' not in txt
    assert data['text'].startswith('示例课') and '90514180' in data['text']
    assert data['monday']=='2027-02-22'
    assert json.loads(fixture('<div>2026-2027-1</div>'+lesson))['monday']=='2026-08-31'
    assert json.loads(fixture('<div>2026-2027-1</div><div>2026-2027-2</div>'+lesson))['monday']==''
    assert json.loads(fixture('<div>起始日期 2026-8-31</div>'+box+lesson))['monday']=='2026-08-31'
    assert json.loads(fixture('<div>起始日期 2026-8-31</div><div>14:00~16:25 2(6,7,8)</div>'))==dict(text='',monday='2026-08-31',explicitMonday=True)
    assert fixture('<input type=password>'+lesson)==''
    assert fixture('<p>请输入验证码</p>')==''
    assert fixture('<iframe style="display:none" srcdoc="'+lesson+'"></iframe>')==''
    assert fixture('<iframe srcdoc="'+lesson+'"></iframe>')==''
    page.route("**/course",lambda rt:rt.fulfill(status=200,content_type='text/html; charset=utf-8',body='<body>'+lesson+'</body>'))
    assert json.loads(fixture('<iframe src="/course"></iframe>'))['text'].startswith("示例课")
    no_date=json.loads(fixture('<iframe src="/course"></iframe>'))
    assert no_date["monday"]==""
    split=json.loads(fixture(box+'<iframe src="/course"></iframe>'))
    assert split["monday"]=="2027-02-22" and not split["explicitMonday"] and not split.get("reviewDate")
    split_date=json.loads(fixture('<div>起始日期 2027-2-22</div><iframe src="/course"></iframe>'))
    assert split_date["monday"]=="2027-02-22" and split_date["explicitMonday"]
    split_conflict=json.loads(fixture('<div>起始日期 2026-8-31</div>'+box+'<iframe src="/course"></iframe>'))
    assert split_conflict["monday"]=="2027-02-22" and split_conflict["reviewDate"]
    two_selects=json.loads(fixture(box+box.replace(" selected","").replace("<option>2026-2027-1","<option selected>2026-2027-1")+'<iframe src="/course"></iframe>'))
    assert two_selects["reviewDate"]
    unknown=json.loads(fixture(box.replace("2026-2027","2027-2028")+'<iframe src="/course"></iframe>'))
    assert unknown["monday"]=="" and unknown["reviewDate"]
    unknown_grid=json.loads(fixture(box.replace("2026-2027","2027-2028")))
    assert unknown_grid["reviewDate"] and not unknown_grid["monday"] and not unknown_grid["text"]
    mixed_grid=json.loads(fixture('<div>起始日期 2026-08-31</div><div>起始日期 2027-02-22</div>'))
    assert mixed_grid["reviewDate"] and not mixed_grid["monday"] and not mixed_grid["text"]
    assert fixture('<iframe src="https://example.invalid/course"></iframe>')==''
    assert fixture('<iframe style="display:none" src="/course"></iframe>')==""
    assert fixture('<iframe style="visibility:hidden" src="/course"></iframe>')==""
    assert fixture('<input type=password><iframe src="/course"></iframe>')==""
    page.route("**/signin",lambda rt:rt.fulfill(status=200,content_type='text/html; charset=utf-8',body='<body><input type=password></body>'))
    assert fixture(lesson+'<iframe src="/signin"></iframe>')==""
    assert json.loads(fixture(lesson+'<iframe style="display:none" src="/signin"></iframe>'))["text"].startswith("示例课")
    page.route("**/nextTerm",lambda rt:rt.fulfill(status=200,content_type='text/html; charset=utf-8',body='<body>'+box+lesson+'</body>'))
    alternate=json.loads(fixture('<div>起始日期 2026-08-31</div><iframe src="/nextTerm"></iframe>'))
    assert alternate["monday"]=="2027-02-22" and alternate["reviewDate"] is True and not alternate["explicitMonday"]
    assert json.loads(fixture('<div>起始日期 2026-8-31</div>'+box+lesson))["reviewDate"] is True
    assert "reviewDate" not in json.loads(fixture('<div>起始日期 2027-2-22</div>'+box+lesson))
    assert json.loads(fixture(lesson.replace("示例课</div>", "示例课</div><div>免听 重修</div>")))["text"].startswith("示例课\n免听 重修\n")
    flagged=lesson.replace("示例课</div>", "示例课</div><div>课程标签：【免听/重修】</div>")
    assert json.loads(fixture(flagged))["text"].startswith("示例课\n课程标签:【免听/重修】\n")
    square=lesson.replace("示例课</div>", "线性代数</div><div>[免听]</div>").replace("90514180","91234569")
    assert json.loads(fixture(square))["text"].startswith("线性代数\n[免听]\n91234569")
    assert "\n线性代数\n[免听]\n91234569" in json.loads(fixture(lesson+square))["text"]
    tagged=lesson.replace("示例课</div>", "示例课</div><div>重修</div><div>免听</div>")
    result=json.loads(fixture('<div>学生(123456789)</div>'+tagged+lesson.replace("90514180","11212420")))
    assert result["text"].startswith("示例课\n重修\n免听\n90514180")
    assert "123456789" not in result["text"] and "11212420" in result["text"]
    assert json.loads(fixture(lesson.replace("90514180","课程代码：０７５１４１８０")))["text"].startswith("示例课\n课程代码:07514180")
    assert json.loads(fixture('<div>２０２６－２０２７－２</div>'+lesson))["monday"]=="2027-02-22"
    assert json.loads(fixture('<div style="display:none">起始日期 2026-8-31</div>'+box+lesson))["monday"]=="2027-02-22"
    assert fixture('<div style="display:none">'+lesson+'</div>')==""
    assert fixture(lesson+'<div>'+"x"*250001+"</div>")==""
    banner=fixture('<div>林知夏（1000000001） 返回</div>'+box+lesson)
    assert json.loads(banner)["student"]=="林知夏" and "1000000001" not in banner
    assert "student" not in json.loads(fixture('<div>周老师(000000)</div>'+lesson))
    assert "student" not in json.loads(fixture('<div>林知夏(1000000001)</div><div>张小云(1000000002)</div>'+lesson))
    assert json.loads(fixture('<div>姓名：张小云</div>'+lesson))["student"]=="张小云"
    assert fixture('<div>林知夏(1000000001)</div><input type=password>'+lesson)==""
    assert "student" not in json.loads(fixture('<div style="display:none">张小云(1000000002)</div>'+lesson))
    assert json.loads(fixture('<div>林知夏(1000000001)</div><div>起始日期 2026-8-31</div>'))["student"]=="林知夏"
    assert json.loads(fixture(lesson.replace("已安排课时(3)","")))["text"].startswith("示例课")
    # Test rendered table cells and line breaks, without sending header data to Java.
    logistics=Path(__file__).with_name("logistics.html").read_text(encoding="utf-8")
    log=json.loads(fixture(logistics))
    assert log["student"]=="林知夏" and log["monday"]=="2026-08-31"
    assert "1000000001" not in str(log) and "林知夏" not in log["text"]
    assert log["text"].startswith("示例物流课") and log["text"].count("教学楼1703 周老师")==2
    classes=os.getenv("AHNU_TEST_CLASSES") or os.getenv("KEXU_TEST_CLASSES")
    if classes:
        import subprocess
        subprocess.run(["java","-cp",classes,"ImportTest","周老师"],
                       input=log["text"].encode("utf-8"),check=True)
        course_list=Path(__file__).with_name("courses.html").read_text(encoding="utf-8")
        page.route("**/allSubjects",lambda rt:rt.fulfill(status=200,content_type='text/html; charset=utf-8',body=course_list))
        info=json.loads(fixture('<div>教务首页</div><iframe src="/allSubjects"></iframe>'))
        subprocess.run(["java","-cp",classes,"OfflineFlowTest",info["monday"]],
                       input=info["text"].encode("utf-8"),check=True)
    page.goto("https://example.invalid/test")
    assert fixture(lesson)==''
    browser.close()
    print("52 browser assertions passed")
