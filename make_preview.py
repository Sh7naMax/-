from pathlib import Path as P
from shutil import copytree,ignore_patterns,copy2
import sys
kit=P(__file__).resolve().parent
source=P(sys.argv[1]);dest=P(sys.argv[2]);copytree(source,dest,ignore=ignore_patterns('build','.gradle','google-services.json','local.properties','.github','OrderMessages.kt','WorkerApiClient.kt'))
app=dest/'app';gradle=app/'build.gradle.kts';gradle.write_text('\n'.join(x for x in gradle.read_text().replace('applicationId = "com.sh7namax.admin"','applicationId = "com.sh7namax.admin.preview"').splitlines() if not ('google-services' in x or 'firebase-messaging' in x)))
main=app/'src/main';d=main/'java/com/sh7namax/admin';copy2(kit/'PreviewActivity.kt',d/'MainActivity.kt')
p=d/'ui/MainAdminScreen.kt';s=p.read_text().replace('TextButton(onClick={create=true})','TextButton(enabled=false,onClick={create=true})');a=s.index('            6 -> TripleLinkAndKeysTab(');b=s.index('            9 ->',a);s=s[:a]+'''            6 -> Hint("نسخة للمعاينة فقط، غير متصلة بأي خادم. لا تدخل بيانات حقيقية.")
'''+s[b:];p.write_text(s)
(main/'AndroidManifest.xml').write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
<uses-permission android:name="android.permission.INTERNET" tools:node="remove"/>
<application android:label="Sh7naMax Preview" android:allowBackup="false" android:supportsRtl="true" android:theme="@android:style/Theme.Material.NoActionBar" android:icon="@drawable/ic_order">
<activity android:name=".MainActivity" android:exported="true" android:windowSoftInputMode="adjustResize"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity></application></manifest>''')
