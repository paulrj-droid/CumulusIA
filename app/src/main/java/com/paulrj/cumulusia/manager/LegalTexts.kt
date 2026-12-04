package com.paulrj.cumulusia.manager

/**
 * 📜 (4-dic-2026) «Términos de uso» y «Créditos y licencias» en los 13 idiomas además del español
 * (el texto en español sigue en MainActivity: si el idioma no está aquí, se muestra ese).
 * Los nombres de programas, modelos, empresas y licencias, y los enlaces, se dejan tal cual.
 */
object LegalTexts {
    /** Términos de uso en el idioma [lang] (o null = usar el español). */
    fun terms(lang: String): String? = TERMS[lang]
    /** Encabezado de Créditos y licencias en el idioma [lang] (o null = usar el español). */
    fun credits(lang: String): String? = CREDITS[lang]

    private val TERMS: Map<String, String> = mapOf(
        "en" to """
By using Cumulus you accept these terms.

1. The AI can make mistakes
Answers, images, voices and videos are created by artificial intelligence and may contain errors, be outdated or be inaccurate. They do not replace the opinion of a professional (doctor, lawyer, financial advisor or other). Check important information before using it.

2. Your responsibility
You are responsible for what you ask for and how you use what the app creates. Do not use Cumulus for anything illegal or to harm other people.

3. Prohibited use of the image AIs
The AIs that create and edit images on the phone (Stable Diffusion 1.5 from Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 and ControlNet) are used under the CreativeML OpenRAIL-M, OpenRAIL++ and OpenRAIL licenses. Those licenses forbid using them, and you agree not to use them:
a) in any way that violates any applicable national or international law or regulation;
b) to exploit, harm or attempt to harm minors in any way;
c) to generate or disseminate verifiably false information with the purpose of harming others;
d) to generate or disseminate personal data that could be used to harm a person;
e) to defame, disparage or otherwise harass others;
f) for fully automated decision-making that adversely affects a person's legal rights or creates or modifies binding, enforceable obligations;
g) to discriminate against or harm individuals or groups based on their social behavior or known or predicted personal characteristics;
h) to exploit the vulnerabilities of a group based on age or social, physical or mental characteristics in order to distort their behavior in a way that causes or is likely to cause physical or psychological harm;
i) to discriminate against individuals or groups based on legally protected characteristics or categories;
j) to provide medical advice or interpret medical results;
k) to generate or disseminate information for the administration of justice, law enforcement, immigration or asylum processes, such as predicting that someone will commit fraud or a crime.
These same restrictions apply to the images you create with them and to anyone you share them with. Full license: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Content not allowed
Cumulus does not create sexual or nude content, and never content that sexualizes minors: those requests are blocked. You must also not use it to impersonate another person, to create misleading images of real people without their permission, or to create content that promotes hate or violence.

5. Voices
Record or upload only your own voice, or the voice of someone who gave you permission. Cloning a person's voice without their permission is prohibited.

6. Models you download
The AI models you download or upload (GGUF, LiteRT-LM, .onnx voices) belong to their authors and have their own licenses and usage rules, which you must follow.

7. Cloud AI (optional)
It is used only if you turn it on, with your own key. In that case your messages, the conversation and the photos you send are sent over the internet to the service you choose (Claude, Gemini, ChatGPT or another), which processes them under its own terms and privacy policy. What you use from that service is charged to your account. Videos created from an image are made by Google's Gemini Omni with your Gemini key: Cumulus tells you the cost and asks you before creating them, they are charged to your Google account and they carry Google's invisible SynthID watermark. Claude is a trademark of Anthropic; Gemini, of Google; ChatGPT, of OpenAI; OpenRouter, Groq, DeepSeek and Mistral, of their respective companies. Cumulus is not affiliated with any of them.

8. Reporting content
If an answer or an image is offensive or inappropriate, tap the little flag 🚩 below it to report it.

9. No warranty
Cumulus is provided "as is". To the extent permitted by law, we are not responsible for damages resulting from the use of content created by the AI.
""".trim(),
        "ru" to """
Используя Cumulus, вы принимаете эти условия.

1. ИИ может ошибаться
Ответы, изображения, голоса и видео создаются искусственным интеллектом и могут содержать ошибки, быть устаревшими или неточными. Они не заменяют мнение специалиста (врача, юриста, финансового консультанта или другого). Проверяйте важную информацию, прежде чем ею пользоваться.

2. Ваша ответственность
Вы отвечаете за то, о чём просите, и за то, как используете то, что создаёт приложение. Не используйте Cumulus для чего-либо незаконного или для причинения вреда другим людям.

3. Запрещённое использование ИИ для изображений
ИИ, которые создают и изменяют изображения на телефоне (Stable Diffusion 1.5 от Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 и ControlNet), используются по лицензиям CreativeML OpenRAIL-M, OpenRAIL++ и OpenRAIL. Эти лицензии запрещают их использовать, и вы соглашаетесь не использовать их:
a) любым способом, нарушающим национальные или международные законы и правила;
b) для эксплуатации несовершеннолетних, причинения им вреда или попыток причинить им вред в любой форме;
c) для создания или распространения заведомо ложной информации с целью навредить другим;
d) для создания или распространения персональных данных, которые могут быть использованы во вред человеку;
e) для клеветы, унижения или преследования других людей;
f) для полностью автоматического принятия решений, которые затрагивают законные права человека или создают либо изменяют обязательные к исполнению обязательства;
g) для дискриминации людей или групп или причинения им вреда из-за их социального поведения или их известных или предполагаемых личных характеристик;
h) для использования уязвимости группы из-за её возраста или социальных, физических или психических особенностей с целью изменить её поведение так, что это причиняет или может причинить физический или психологический вред;
i) для дискриминации людей или групп по признакам или категориям, защищённым законом;
j) для медицинских советов или толкования медицинских результатов;
k) для создания или распространения информации для правосудия, правоохранительных органов или процедур иммиграции и убежища, например для предсказания того, что кто-то совершит мошенничество или преступление.
Эти же ограничения распространяются на изображения, которые вы с их помощью создаёте, и на тех, кому вы их передаёте. Полная лицензия: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Запрещённый контент
Cumulus не создаёт сексуальный контент и обнажённые изображения и никогда не создаёт контент, сексуализирующий несовершеннолетних: такие запросы блокируются. Также нельзя использовать приложение, чтобы выдавать себя за другого человека, создавать вводящие в заблуждение изображения реальных людей без их разрешения или создавать контент, пропагандирующий ненависть или насилие.

5. Голоса
Записывайте или загружайте только свой собственный голос или голос человека, который дал вам на это разрешение. Клонировать голос человека без его разрешения запрещено.

6. Модели, которые вы скачиваете
ИИ-модели, которые вы скачиваете или загружаете (GGUF, LiteRT-LM, голоса .onnx), принадлежат их авторам и имеют собственные лицензии и правила использования, которые вы обязаны соблюдать.

7. Облачный ИИ (по желанию)
Используется только если вы его включите, и с вашим собственным ключом. В этом случае ваши сообщения, разговор и отправленные фото передаются через интернет выбранному вами сервису (Claude, Gemini, ChatGPT или другому), который обрабатывает их по своим условиям и политике конфиденциальности. То, чем вы пользуетесь в этом сервисе, оплачивается с вашего аккаунта. Видео, создаваемые из изображения, делает Gemini Omni от Google с вашим ключом Gemini: Cumulus сообщает стоимость и спрашивает перед созданием; они оплачиваются с вашего аккаунта Google и содержат невидимый водяной знак SynthID от Google. Claude — товарный знак Anthropic; Gemini — Google; ChatGPT — OpenAI; OpenRouter, Groq, DeepSeek и Mistral — соответствующих компаний. Cumulus не связан ни с одной из них.

8. Жалоба на контент
Если ответ или изображение оскорбительны или неуместны, нажмите на флажок 🚩 под ними, чтобы пожаловаться.

9. Без гарантий
Cumulus предоставляется «как есть». В пределах, разрешённых законом, мы не несём ответственности за ущерб, возникший в результате использования контента, созданного ИИ.
""".trim(),
        "zh" to """
使用 Cumulus 即表示你接受以下条款。

1. AI 可能出错
回答、图片、语音和视频由人工智能生成，可能包含错误、已经过时或不准确。它们不能替代专业人士（医生、律师、理财顾问或其他人士）的意见。使用重要信息之前请先核实。

2. 你的责任
你要对你提出的请求以及你如何使用本应用生成的内容负责。不要将 Cumulus 用于任何违法行为，也不要用来伤害他人。

3. 图像 AI 的禁止用途
在手机上生成和修改图片的 AI（Qualcomm AI Hub 的 Stable Diffusion 1.5、DreamShaper 8 LCM、SDXS-512 和 ControlNet）依据 CreativeML OpenRAIL-M、OpenRAIL++ 和 OpenRAIL 许可证使用。这些许可证禁止以下用途，你同意不会将其用于：
a) 以任何违反国家或国际法律法规的方式使用；
b) 以任何方式剥削、伤害或企图伤害未成年人；
c) 生成或传播可证实为虚假的信息以伤害他人；
d) 生成或传播可能被用来伤害某人的个人数据；
e) 诽谤、贬低或骚扰他人；
f) 进行完全自动化的决策，从而影响某人的合法权利，或创设、改变具有约束力的义务；
g) 因个人或群体的社会行为或已知、推测的个人特征而歧视或伤害他们；
h) 利用某一群体因年龄或社会、身体、心理特征而存在的弱点，改变其行为，并因此造成或可能造成身体或心理伤害；
i) 因受法律保护的特征或类别而歧视个人或群体；
j) 提供医疗建议或解读医疗结果；
k) 生成或传播用于司法、执法或移民、庇护程序的信息，例如预测某人会实施欺诈或犯罪。
这些限制同样适用于你用它们生成的图片，以及你分享给的任何人。完整许可证：https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. 不允许的内容
Cumulus 不生成色情或裸露内容，绝不生成将未成年人性化的内容：此类请求会被拦截。你也不得用它冒充他人、在未经许可的情况下生成真实人物的误导性图片，或生成宣扬仇恨或暴力的内容。

5. 声音
只录制或上传你自己的声音，或已获得本人许可的他人声音。禁止在未经本人许可的情况下克隆其声音。

6. 你下载的模型
你下载或上传的 AI 模型（GGUF、LiteRT-LM、.onnx 语音）属于其作者，并有各自的许可证和使用规则，你必须遵守。

7. 云端 AI（可选）
只有在你开启并使用你自己的密钥时才会使用。此时，你的消息、对话以及你发送的照片会通过互联网发送到你选择的服务（Claude、Gemini、ChatGPT 或其他），由该服务按照其自身的条款和隐私政策处理。你使用该服务产生的费用由你的账户支付。由图片生成的视频由 Google 的 Gemini Omni 使用你的 Gemini 密钥制作：Cumulus 会先告诉你费用并征求你的同意，费用由你的 Google 账户支付，视频带有 Google 的隐形水印 SynthID。Claude 是 Anthropic 的商标；Gemini 是 Google 的商标；ChatGPT 是 OpenAI 的商标；OpenRouter、Groq、DeepSeek 和 Mistral 属于其各自的公司。Cumulus 与它们均无关联。

8. 举报内容
如果某条回答或某张图片具有冒犯性或不恰当，请点击其下方的小旗子 🚩 进行举报。

9. 无担保
Cumulus 按"现状"提供。在法律允许的范围内，我们不对因使用 AI 生成内容而造成的损失承担责任。
""".trim(),
        "ko" to """
Cumulus를 사용하면 다음 약관에 동의하는 것입니다.

1. AI는 틀릴 수 있습니다
답변, 이미지, 음성, 동영상은 인공지능이 만들며 오류가 있거나, 오래되었거나, 부정확할 수 있습니다. 전문가(의사, 변호사, 재정 상담사 등)의 의견을 대신하지 않습니다. 중요한 정보는 사용하기 전에 확인하세요.

2. 사용자의 책임
요청하는 내용과 앱이 만든 결과물을 사용하는 방식에 대한 책임은 사용자에게 있습니다. Cumulus를 불법적인 일이나 다른 사람에게 해를 끼치는 데 사용하지 마세요.

3. 이미지 AI의 금지된 사용
휴대폰에서 이미지를 만들고 수정하는 AI(Qualcomm AI Hub의 Stable Diffusion 1.5, DreamShaper 8 LCM, SDXS-512, ControlNet)는 CreativeML OpenRAIL-M, OpenRAIL++, OpenRAIL 라이선스에 따라 사용됩니다. 이 라이선스들은 다음 용도를 금지하며, 사용자는 다음 용도로 사용하지 않는 데 동의합니다:
a) 국내외 법률이나 규정을 위반하는 모든 방식;
b) 어떤 방식으로든 미성년자를 착취하거나, 해치거나, 해치려고 시도하는 것;
c) 다른 사람에게 해를 끼칠 목적으로 명백히 거짓인 정보를 만들거나 퍼뜨리는 것;
d) 사람에게 해를 끼치는 데 쓰일 수 있는 개인 정보를 만들거나 퍼뜨리는 것;
e) 다른 사람을 명예훼손하거나, 비하하거나, 괴롭히는 것;
f) 사람의 법적 권리에 영향을 주거나 구속력 있는 의무를 만들거나 바꾸는 완전 자동화된 결정을 내리는 것;
g) 사회적 행동이나 알려진 또는 추정되는 개인적 특성을 이유로 개인이나 집단을 차별하거나 해치는 것;
h) 나이나 사회적·신체적·정신적 특성으로 인한 집단의 취약점을 악용하여 그 행동을 바꾸고 신체적 또는 정신적 피해를 주거나 줄 수 있게 하는 것;
i) 법으로 보호되는 특성이나 범주를 이유로 개인이나 집단을 차별하는 것;
j) 의료 조언을 하거나 의료 결과를 해석하는 것;
k) 사법, 법 집행, 이민 또는 망명 절차를 위한 정보를 만들거나 퍼뜨리는 것(예: 누군가가 사기나 범죄를 저지를 것이라고 예측하는 것).
이와 같은 제한은 이 AI로 만든 이미지와 그 이미지를 공유받는 사람에게도 적용됩니다. 전체 라이선스: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. 허용되지 않는 콘텐츠
Cumulus는 성적인 콘텐츠나 노출 콘텐츠를 만들지 않으며, 미성년자를 성적으로 다루는 콘텐츠는 절대 만들지 않습니다. 그런 요청은 차단됩니다. 또한 다른 사람을 사칭하거나, 실제 인물의 오해를 부르는 이미지를 본인 허락 없이 만들거나, 증오나 폭력을 조장하는 콘텐츠를 만드는 데 사용해서는 안 됩니다.

5. 음성
자신의 목소리나 허락을 받은 사람의 목소리만 녹음하거나 업로드하세요. 본인의 허락 없이 사람의 목소리를 복제하는 것은 금지되어 있습니다.

6. 다운로드하는 모델
사용자가 다운로드하거나 업로드하는 AI 모델(GGUF, LiteRT-LM, .onnx 음성)은 해당 제작자의 것이며, 각자의 라이선스와 이용 규칙이 있으니 반드시 지켜야 합니다.

7. 클라우드 AI(선택)
사용자가 켰을 때만, 사용자 본인의 키로 사용됩니다. 이 경우 사용자의 메시지, 대화, 보낸 사진이 인터넷을 통해 사용자가 선택한 서비스(Claude, Gemini, ChatGPT 등)로 전송되며, 해당 서비스는 자체 약관과 개인정보 처리방침에 따라 이를 처리합니다. 해당 서비스 이용 요금은 사용자 계정에 청구됩니다. 이미지로 만드는 동영상은 사용자의 Gemini 키로 Google의 Gemini Omni가 만듭니다. Cumulus는 만들기 전에 비용을 알려 주고 확인을 받으며, 요금은 사용자의 Google 계정에 청구되고 동영상에는 Google의 보이지 않는 워터마크 SynthID가 들어갑니다. Claude는 Anthropic의 상표, Gemini는 Google의 상표, ChatGPT는 OpenAI의 상표이며, OpenRouter, Groq, DeepSeek, Mistral은 각 회사의 상표입니다. Cumulus는 이들 중 어느 곳과도 관련이 없습니다.

8. 콘텐츠 신고
답변이나 이미지가 불쾌하거나 부적절하면, 그 아래에 있는 작은 깃발 🚩을 눌러 신고하세요.

9. 보증 없음
Cumulus는 "있는 그대로" 제공됩니다. 법이 허용하는 범위에서, AI가 만든 콘텐츠를 사용하여 발생한 손해에 대해 우리는 책임지지 않습니다.
""".trim(),
        "ja" to """
Cumulus を使用することで、以下の規約に同意したものとみなされます。

1. AI は間違えることがあります
回答、画像、音声、動画は人工知能によって作成され、誤りを含んでいたり、古かったり、不正確だったりすることがあります。専門家（医師、弁護士、ファイナンシャルアドバイザーなど）の意見に代わるものではありません。重要な情報は使う前に確認してください。

2. あなたの責任
あなたが依頼する内容と、アプリが作成したものの使い方については、あなたが責任を負います。Cumulus を違法な目的や他人を傷つける目的で使わないでください。

3. 画像 AI の禁止用途
スマホ上で画像を作成・編集する AI（Qualcomm AI Hub の Stable Diffusion 1.5、DreamShaper 8 LCM、SDXS-512、ControlNet）は、CreativeML OpenRAIL-M、OpenRAIL++、OpenRAIL ライセンスに基づいて使用されています。これらのライセンスは次の用途を禁止しており、あなたは次の用途に使用しないことに同意します：
a) 国内外の法律や規則に違反するあらゆる方法での使用；
b) いかなる形であれ、未成年者を搾取し、傷つけ、または傷つけようとすること；
c) 他人を傷つける目的で、明らかに虚偽の情報を作成または拡散すること；
d) 人を傷つけるために使われうる個人データを作成または拡散すること；
e) 他人を中傷、侮辱、または嫌がらせすること；
f) 人の法的権利に影響を与える、または拘束力のある義務を生じさせたり変更したりする、完全に自動化された意思決定を行うこと；
g) 社会的行動や、既知または推測される個人的特徴を理由に、個人や集団を差別したり傷つけたりすること；
h) 年齢や社会的・身体的・精神的特徴による集団の弱さにつけ込み、その行動を変えて身体的または精神的な害を与える、または与えるおそれがあること；
i) 法律で保護された特徴やカテゴリーを理由に、個人や集団を差別すること；
j) 医療上の助言をしたり、医療結果を解釈したりすること；
k) 司法、法執行、移民・難民手続きのための情報を作成または拡散すること（例：誰かが詐欺や犯罪を犯すと予測すること）。
これらの制限は、それらで作成した画像と、その画像を共有した相手にも適用されます。ライセンス全文：https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. 許可されていないコンテンツ
Cumulus は性的なコンテンツやヌードを作成せず、未成年者を性的に扱うコンテンツは決して作成しません。そのような依頼はブロックされます。また、他人になりすましたり、実在の人物の誤解を招く画像を本人の許可なく作成したり、憎悪や暴力を助長するコンテンツを作成したりするために使用してはいけません。

5. 音声
録音またはアップロードするのは、自分自身の声か、許可をくれた人の声だけにしてください。本人の許可なく人の声をクローンすることは禁止されています。

6. ダウンロードするモデル
あなたがダウンロードまたはアップロードする AI モデル（GGUF、LiteRT-LM、.onnx 音声）はその作者のものであり、それぞれ独自のライセンスと利用ルールがあります。あなたはそれを守る必要があります。

7. クラウド AI（任意）
あなたがオンにした場合のみ、あなた自身のキーで使用されます。その場合、あなたのメッセージ、会話、送信した写真は、インターネットを通じてあなたが選んだサービス（Claude、Gemini、ChatGPT など）に送られ、そのサービス独自の規約とプライバシーポリシーに従って処理されます。そのサービスの利用料金はあなたのアカウントに請求されます。画像から作成される動画は、あなたの Gemini キーを使って Google の Gemini Omni が作成します。Cumulus は作成前に費用を伝えて確認し、料金はあなたの Google アカウントに請求され、動画には Google の見えない透かし SynthID が入ります。Claude は Anthropic の商標、Gemini は Google の商標、ChatGPT は OpenAI の商標、OpenRouter、Groq、DeepSeek、Mistral はそれぞれの企業の商標です。Cumulus はそのいずれとも関係がありません。

8. コンテンツの報告
回答や画像が不快または不適切な場合は、その下にある小さな旗 🚩 をタップして報告してください。

9. 無保証
Cumulus は「現状のまま」提供されます。法律で認められる範囲で、AI が作成したコンテンツの使用によって生じた損害について、私たちは責任を負いません。
""".trim(),
        "pt" to """
Ao usar o Cumulus, você aceita estes termos.

1. A IA pode errar
As respostas, imagens, vozes e vídeos são criados por uma inteligência artificial e podem ter erros, estar desatualizados ou ser imprecisos. Eles não substituem a opinião de um profissional (médico, advogado, consultor financeiro ou outro). Revise as informações importantes antes de usá-las.

2. Sua responsabilidade
Você é responsável pelo que pede e por como usa o que o app cria. Não use o Cumulus para nada ilegal nem para prejudicar outras pessoas.

3. Uso proibido das IAs de imagens
As IAs que criam e editam imagens no telefone (Stable Diffusion 1.5 da Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 e ControlNet) são usadas sob as licenças CreativeML OpenRAIL-M, OpenRAIL++ e OpenRAIL. Essas licenças proíbem usá-las, e você aceita não usá-las:
a) de qualquer forma que viole leis ou regulamentos nacionais ou internacionais;
b) para explorar, prejudicar ou tentar prejudicar menores de idade de qualquer forma;
c) para criar ou divulgar informações comprovadamente falsas com o objetivo de prejudicar outras pessoas;
d) para criar ou divulgar dados pessoais que possam ser usados para prejudicar uma pessoa;
e) para difamar, menosprezar ou assediar outras pessoas;
f) para tomar decisões totalmente automáticas que afetem os direitos legais de uma pessoa ou que criem ou alterem obrigações exigíveis;
g) para discriminar ou prejudicar pessoas ou grupos por seu comportamento social ou por suas características pessoais, conhecidas ou supostas;
h) para se aproveitar das vulnerabilidades de um grupo por sua idade ou por suas características sociais, físicas ou mentais, de forma a mudar seu comportamento e causar, ou poder causar, dano físico ou psicológico;
i) para discriminar pessoas ou grupos por características ou categorias protegidas por lei;
j) para dar conselhos médicos ou interpretar resultados médicos;
k) para criar ou divulgar informações destinadas à administração da justiça, à aplicação da lei ou a processos de imigração ou asilo, como prever que alguém cometerá uma fraude ou um crime.
Essas mesmas restrições se aplicam às imagens que você criar com elas e a quem você as compartilhar. Licença completa: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Conteúdo não permitido
O Cumulus não cria conteúdo sexual nem de nudez, e nunca conteúdo que sexualize menores: esses pedidos são bloqueados. Você também não deve usá-lo para se passar por outra pessoa, para criar imagens enganosas de pessoas reais sem a permissão delas nem para criar conteúdo que promova o ódio ou a violência.

5. Vozes
Grave ou envie apenas a sua própria voz, ou a de alguém que lhe deu permissão. Clonar a voz de uma pessoa sem a permissão dela é proibido.

6. Modelos que você baixa
Os modelos de IA que você baixa ou envia (GGUF, LiteRT-LM, vozes .onnx) pertencem aos seus autores e têm suas próprias licenças e regras de uso, que você deve cumprir.

7. IA na nuvem (opcional)
Ela só é usada se você a ativar e com a sua própria chave. Nesse caso, suas mensagens, a conversa e as fotos que você enviar são mandadas pela internet ao serviço que você escolher (Claude, Gemini, ChatGPT ou outro), que as processa segundo seus próprios termos e sua política de privacidade. O que você usar desse serviço é cobrado na sua conta. Os vídeos criados a partir de uma imagem são feitos pelo Gemini Omni do Google com a sua chave do Gemini: o Cumulus informa o custo e pergunta antes de criá-los, eles são cobrados na sua conta do Google e levam a marca d'água invisível SynthID do Google. Claude é uma marca da Anthropic; Gemini, do Google; ChatGPT, da OpenAI; OpenRouter, Groq, DeepSeek e Mistral, de suas respectivas empresas. O Cumulus não tem relação com nenhuma delas.

8. Denunciar conteúdo
Se uma resposta ou uma imagem for ofensiva ou inadequada, toque na bandeirinha 🚩 que fica embaixo dela para denunciá-la.

9. Sem garantias
O Cumulus é fornecido "no estado em que se encontra". Na medida permitida pela lei, não nos responsabilizamos pelos danos resultantes do uso do conteúdo criado pela IA.
""".trim(),
        "de" to """
Mit der Nutzung von Cumulus akzeptierst du diese Bedingungen.

1. Die KI kann sich irren
Antworten, Bilder, Stimmen und Videos werden von einer künstlichen Intelligenz erstellt und können Fehler enthalten, veraltet oder ungenau sein. Sie ersetzen nicht die Meinung einer Fachperson (Arzt, Anwalt, Finanzberater oder andere). Überprüfe wichtige Informationen, bevor du sie verwendest.

2. Deine Verantwortung
Du bist verantwortlich für das, was du anforderst, und dafür, wie du nutzt, was die App erstellt. Verwende Cumulus nicht für Illegales und nicht, um anderen Menschen zu schaden.

3. Verbotene Nutzung der Bild-KIs
Die KIs, die auf dem Telefon Bilder erstellen und bearbeiten (Stable Diffusion 1.5 von Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 und ControlNet), werden unter den Lizenzen CreativeML OpenRAIL-M, OpenRAIL++ und OpenRAIL genutzt. Diese Lizenzen verbieten ihre Nutzung, und du verpflichtest dich, sie nicht zu nutzen:
a) auf eine Weise, die nationale oder internationale Gesetze oder Vorschriften verletzt;
b) um Minderjährige auf irgendeine Weise auszubeuten, ihnen zu schaden oder zu versuchen, ihnen zu schaden;
c) um nachweislich falsche Informationen zu erstellen oder zu verbreiten, um anderen zu schaden;
d) um personenbezogene Daten zu erstellen oder zu verbreiten, die genutzt werden können, um einer Person zu schaden;
e) um andere Menschen zu verleumden, herabzusetzen oder zu belästigen;
f) für vollständig automatisierte Entscheidungen, die die gesetzlichen Rechte einer Person beeinträchtigen oder durchsetzbare Verpflichtungen schaffen oder ändern;
g) um Personen oder Gruppen aufgrund ihres sozialen Verhaltens oder ihrer bekannten oder vermuteten persönlichen Merkmale zu diskriminieren oder ihnen zu schaden;
h) um die Schwächen einer Gruppe aufgrund ihres Alters oder ihrer sozialen, körperlichen oder geistigen Merkmale auszunutzen, sodass ihr Verhalten verändert wird und ihr dadurch körperlicher oder psychischer Schaden entsteht oder entstehen kann;
i) um Personen oder Gruppen aufgrund gesetzlich geschützter Merkmale oder Kategorien zu diskriminieren;
j) um medizinische Ratschläge zu geben oder medizinische Ergebnisse zu deuten;
k) um Informationen für die Rechtspflege, die Strafverfolgung oder Einwanderungs- und Asylverfahren zu erstellen oder zu verbreiten, etwa um vorherzusagen, dass jemand einen Betrug oder eine Straftat begehen wird.
Dieselben Einschränkungen gelten für die Bilder, die du mit ihnen erstellst, und für alle, mit denen du sie teilst. Vollständige Lizenz: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Nicht erlaubte Inhalte
Cumulus erstellt keine sexuellen Inhalte oder Nacktdarstellungen und niemals Inhalte, die Minderjährige sexualisieren: Solche Anfragen werden blockiert. Du darfst die App auch nicht nutzen, um dich als eine andere Person auszugeben, irreführende Bilder realer Personen ohne deren Erlaubnis zu erstellen oder Inhalte zu erstellen, die Hass oder Gewalt fördern.

5. Stimmen
Nimm nur deine eigene Stimme auf oder lade nur diese hoch, oder die Stimme von jemandem, der dir die Erlaubnis gegeben hat. Die Stimme einer Person ohne ihre Erlaubnis zu klonen ist verboten.

6. Modelle, die du herunterlädst
Die KI-Modelle, die du herunterlädst oder hochlädst (GGUF, LiteRT-LM, .onnx-Stimmen), gehören ihren Urhebern und haben eigene Lizenzen und Nutzungsregeln, die du einhalten musst.

7. Cloud-KI (optional)
Sie wird nur genutzt, wenn du sie einschaltest, und mit deinem eigenen Schlüssel. Dann werden deine Nachrichten, das Gespräch und die Fotos, die du sendest, über das Internet an den von dir gewählten Dienst (Claude, Gemini, ChatGPT oder einen anderen) geschickt, der sie nach seinen eigenen Bedingungen und seiner Datenschutzrichtlinie verarbeitet. Was du von diesem Dienst nutzt, wird deinem Konto berechnet. Videos, die aus einem Bild erstellt werden, macht Googles Gemini Omni mit deinem Gemini-Schlüssel: Cumulus nennt dir die Kosten und fragt dich vorher; sie werden deinem Google-Konto berechnet und tragen Googles unsichtbares Wasserzeichen SynthID. Claude ist eine Marke von Anthropic; Gemini von Google; ChatGPT von OpenAI; OpenRouter, Groq, DeepSeek und Mistral von ihren jeweiligen Unternehmen. Cumulus steht mit keinem von ihnen in Verbindung.

8. Inhalte melden
Wenn eine Antwort oder ein Bild beleidigend oder unangemessen ist, tippe auf das Fähnchen 🚩 darunter, um es zu melden.

9. Keine Gewährleistung
Cumulus wird „wie besehen“ bereitgestellt. Soweit gesetzlich zulässig, haften wir nicht für Schäden, die aus der Nutzung von KI-erstellten Inhalten entstehen.
""".trim(),
        "fr" to """
En utilisant Cumulus, vous acceptez ces conditions.

1. L'IA peut se tromper
Les réponses, images, voix et vidéos sont créées par une intelligence artificielle et peuvent contenir des erreurs, être obsolètes ou inexactes. Elles ne remplacent pas l'avis d'un professionnel (médecin, avocat, conseiller financier ou autre). Vérifiez les informations importantes avant de les utiliser.

2. Votre responsabilité
Vous êtes responsable de ce que vous demandez et de la façon dont vous utilisez ce que l'app crée. N'utilisez pas Cumulus pour quoi que ce soit d'illégal ni pour nuire à d'autres personnes.

3. Utilisation interdite des IA d'images
Les IA qui créent et modifient des images sur le téléphone (Stable Diffusion 1.5 de Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 et ControlNet) sont utilisées sous les licences CreativeML OpenRAIL-M, OpenRAIL++ et OpenRAIL. Ces licences interdisent de les utiliser, et vous acceptez de ne pas les utiliser :
a) d'une manière qui enfreint les lois ou réglementations nationales ou internationales ;
b) pour exploiter, blesser ou tenter de blesser des mineurs de quelque manière que ce soit ;
c) pour créer ou diffuser des informations manifestement fausses dans le but de nuire à autrui ;
d) pour créer ou diffuser des données personnelles pouvant servir à nuire à une personne ;
e) pour diffamer, dénigrer ou harceler d'autres personnes ;
f) pour prendre des décisions entièrement automatisées qui affectent les droits légaux d'une personne, ou qui créent ou modifient des obligations exécutoires ;
g) pour discriminer ou nuire à des personnes ou des groupes en raison de leur comportement social ou de leurs caractéristiques personnelles, connues ou supposées ;
h) pour exploiter les vulnérabilités d'un groupe liées à son âge ou à ses caractéristiques sociales, physiques ou mentales, de façon à modifier son comportement et à lui causer, ou pouvoir lui causer, un préjudice physique ou psychologique ;
i) pour discriminer des personnes ou des groupes en raison de caractéristiques ou de catégories protégées par la loi ;
j) pour donner des conseils médicaux ou interpréter des résultats médicaux ;
k) pour créer ou diffuser des informations destinées à l'administration de la justice, à l'application de la loi ou aux procédures d'immigration ou d'asile, comme prédire qu'une personne commettra une fraude ou un délit.
Ces mêmes restrictions s'appliquent aux images que vous créez avec elles et aux personnes avec qui vous les partagez. Licence complète : https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Contenu interdit
Cumulus ne crée pas de contenu sexuel ni de nudité, et jamais de contenu qui sexualise des mineurs : ces demandes sont bloquées. Vous ne devez pas non plus l'utiliser pour vous faire passer pour une autre personne, pour créer des images trompeuses de personnes réelles sans leur permission, ni pour créer du contenu qui promeut la haine ou la violence.

5. Voix
N'enregistrez ou n'importez que votre propre voix, ou celle d'une personne qui vous en a donné la permission. Cloner la voix d'une personne sans sa permission est interdit.

6. Modèles que vous téléchargez
Les modèles d'IA que vous téléchargez ou importez (GGUF, LiteRT-LM, voix .onnx) appartiennent à leurs auteurs et ont leurs propres licences et règles d'utilisation, que vous devez respecter.

7. IA dans le cloud (facultative)
Elle n'est utilisée que si vous l'activez, avec votre propre clé. Dans ce cas, vos messages, la conversation et les photos que vous envoyez sont transmis par internet au service que vous choisissez (Claude, Gemini, ChatGPT ou autre), qui les traite selon ses propres conditions et sa politique de confidentialité. Ce que vous utilisez de ce service est facturé sur votre compte. Les vidéos créées à partir d'une image sont réalisées par Gemini Omni de Google avec votre clé Gemini : Cumulus vous indique le coût et vous demande avant de les créer ; elles sont facturées sur votre compte Google et portent le filigrane invisible SynthID de Google. Claude est une marque d'Anthropic ; Gemini, de Google ; ChatGPT, d'OpenAI ; OpenRouter, Groq, DeepSeek et Mistral, de leurs entreprises respectives. Cumulus n'a aucun lien avec aucune d'elles.

8. Signaler un contenu
Si une réponse ou une image est offensante ou inappropriée, touchez le petit drapeau 🚩 situé en dessous pour la signaler.

9. Aucune garantie
Cumulus est fourni « tel quel ». Dans la mesure permise par la loi, nous ne sommes pas responsables des dommages résultant de l'utilisation du contenu créé par l'IA.
""".trim(),
        "it" to """
Usando Cumulus accetti questi termini.

1. L'IA può sbagliare
Le risposte, le immagini, le voci e i video sono creati da un'intelligenza artificiale e possono contenere errori, essere non aggiornati o imprecisi. Non sostituiscono il parere di un professionista (medico, avvocato, consulente finanziario o altro). Controlla le informazioni importanti prima di usarle.

2. La tua responsabilità
Sei responsabile di ciò che chiedi e di come usi ciò che l'app crea. Non usare Cumulus per nulla di illegale né per danneggiare altre persone.

3. Uso vietato delle IA per immagini
Le IA che creano e modificano immagini sul telefono (Stable Diffusion 1.5 di Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 e ControlNet) sono usate secondo le licenze CreativeML OpenRAIL-M, OpenRAIL++ e OpenRAIL. Queste licenze vietano di usarle, e tu accetti di non usarle:
a) in qualsiasi modo che violi leggi o regolamenti nazionali o internazionali;
b) per sfruttare, danneggiare o tentare di danneggiare minori in qualsiasi modo;
c) per creare o diffondere informazioni dimostrabilmente false allo scopo di danneggiare altri;
d) per creare o diffondere dati personali che possano essere usati per danneggiare una persona;
e) per diffamare, denigrare o molestare altre persone;
f) per prendere decisioni completamente automatizzate che incidano sui diritti legali di una persona o che creino o modifichino obblighi vincolanti;
g) per discriminare o danneggiare persone o gruppi in base al loro comportamento sociale o alle loro caratteristiche personali, note o presunte;
h) per sfruttare le vulnerabilità di un gruppo legate all'età o a caratteristiche sociali, fisiche o mentali, in modo da alterarne il comportamento e causargli, o poter causargli, un danno fisico o psicologico;
i) per discriminare persone o gruppi in base a caratteristiche o categorie protette dalla legge;
j) per dare consigli medici o interpretare risultati medici;
k) per creare o diffondere informazioni destinate all'amministrazione della giustizia, all'applicazione della legge o a procedure di immigrazione o asilo, come prevedere che qualcuno commetterà una frode o un reato.
Queste stesse restrizioni si applicano alle immagini che crei con esse e a chiunque tu le condivida. Licenza completa: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Contenuti non consentiti
Cumulus non crea contenuti sessuali né di nudo, e mai contenuti che sessualizzino minori: queste richieste vengono bloccate. Inoltre non devi usarla per spacciarti per un'altra persona, per creare immagini ingannevoli di persone reali senza il loro permesso né per creare contenuti che promuovano l'odio o la violenza.

5. Voci
Registra o carica solo la tua voce, o quella di qualcuno che ti ha dato il permesso. Clonare la voce di una persona senza il suo permesso è vietato.

6. Modelli che scarichi
I modelli di IA che scarichi o carichi (GGUF, LiteRT-LM, voci .onnx) appartengono ai loro autori e hanno licenze e regole d'uso proprie, che devi rispettare.

7. IA nel cloud (facoltativa)
Si usa solo se la attivi e con la tua chiave. In quel caso i tuoi messaggi, la conversazione e le foto che invii vengono mandati tramite internet al servizio che scegli (Claude, Gemini, ChatGPT o altro), che li elabora secondo i propri termini e la propria informativa sulla privacy. Ciò che usi di quel servizio viene addebitato sul tuo account. I video creati da un'immagine sono realizzati da Gemini Omni di Google con la tua chiave Gemini: Cumulus ti indica il costo e ti chiede conferma prima di crearli; vengono addebitati sul tuo account Google e portano la filigrana invisibile SynthID di Google. Claude è un marchio di Anthropic; Gemini, di Google; ChatGPT, di OpenAI; OpenRouter, Groq, DeepSeek e Mistral, delle rispettive aziende. Cumulus non ha alcun legame con nessuna di esse.

8. Segnalare contenuti
Se una risposta o un'immagine è offensiva o inappropriata, tocca la bandierina 🚩 sotto di essa per segnalarla.

9. Nessuna garanzia
Cumulus è fornito "così com'è". Nei limiti consentiti dalla legge, non siamo responsabili dei danni derivanti dall'uso dei contenuti creati dall'IA.
""".trim(),
        "id" to """
Dengan menggunakan Cumulus, kamu menyetujui ketentuan ini.

1. AI bisa salah
Jawaban, gambar, suara, dan video dibuat oleh kecerdasan buatan dan bisa mengandung kesalahan, sudah usang, atau tidak akurat. Semua itu tidak menggantikan pendapat profesional (dokter, pengacara, penasihat keuangan, atau lainnya). Periksa informasi penting sebelum menggunakannya.

2. Tanggung jawabmu
Kamu bertanggung jawab atas apa yang kamu minta dan bagaimana kamu menggunakan apa yang dibuat aplikasi. Jangan gunakan Cumulus untuk hal ilegal atau untuk merugikan orang lain.

3. Penggunaan AI gambar yang dilarang
AI yang membuat dan mengubah gambar di ponsel (Stable Diffusion 1.5 dari Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512, dan ControlNet) digunakan di bawah lisensi CreativeML OpenRAIL-M, OpenRAIL++, dan OpenRAIL. Lisensi tersebut melarang penggunaan berikut, dan kamu setuju untuk tidak menggunakannya:
a) dengan cara apa pun yang melanggar hukum atau peraturan nasional maupun internasional;
b) untuk mengeksploitasi, menyakiti, atau mencoba menyakiti anak di bawah umur dengan cara apa pun;
c) untuk membuat atau menyebarkan informasi yang terbukti palsu dengan tujuan merugikan orang lain;
d) untuk membuat atau menyebarkan data pribadi yang dapat digunakan untuk merugikan seseorang;
e) untuk memfitnah, merendahkan, atau melecehkan orang lain;
f) untuk membuat keputusan yang sepenuhnya otomatis yang memengaruhi hak hukum seseorang, atau yang menciptakan atau mengubah kewajiban yang mengikat;
g) untuk mendiskriminasi atau merugikan orang atau kelompok karena perilaku sosial atau karakteristik pribadi mereka, yang diketahui maupun diduga;
h) untuk memanfaatkan kerentanan suatu kelompok karena usia atau karakteristik sosial, fisik, atau mental mereka, sehingga mengubah perilaku mereka dan menyebabkan, atau dapat menyebabkan, kerugian fisik atau psikologis;
i) untuk mendiskriminasi orang atau kelompok berdasarkan karakteristik atau kategori yang dilindungi hukum;
j) untuk memberikan nasihat medis atau menafsirkan hasil medis;
k) untuk membuat atau menyebarkan informasi bagi peradilan, penegakan hukum, atau proses imigrasi atau suaka, seperti memprediksi bahwa seseorang akan melakukan penipuan atau kejahatan.
Pembatasan yang sama berlaku untuk gambar yang kamu buat dengan AI tersebut dan untuk siapa pun yang kamu bagikan. Lisensi lengkap: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Konten yang tidak diizinkan
Cumulus tidak membuat konten seksual atau telanjang, dan tidak pernah membuat konten yang menyeksualisasi anak di bawah umur: permintaan seperti itu diblokir. Kamu juga tidak boleh menggunakannya untuk menyamar sebagai orang lain, membuat gambar menyesatkan tentang orang nyata tanpa izin mereka, atau membuat konten yang mempromosikan kebencian atau kekerasan.

5. Suara
Rekam atau unggah hanya suaramu sendiri, atau suara orang yang sudah memberimu izin. Mengkloning suara seseorang tanpa izinnya dilarang.

6. Model yang kamu unduh
Model AI yang kamu unduh atau unggah (GGUF, LiteRT-LM, suara .onnx) adalah milik pembuatnya dan memiliki lisensi serta aturan penggunaannya sendiri, yang harus kamu patuhi.

7. AI cloud (opsional)
Hanya digunakan jika kamu mengaktifkannya, dengan kuncimu sendiri. Dalam hal itu, pesanmu, percakapan, dan foto yang kamu kirim akan dikirim lewat internet ke layanan yang kamu pilih (Claude, Gemini, ChatGPT, atau lainnya), yang memprosesnya sesuai ketentuan dan kebijakan privasinya sendiri. Penggunaan layanan itu ditagihkan ke akunmu. Video yang dibuat dari gambar dibuat oleh Gemini Omni dari Google dengan kunci Gemini-mu: Cumulus memberitahumu biayanya dan bertanya sebelum membuatnya; biayanya ditagihkan ke akun Google-mu dan video membawa tanda air tak terlihat SynthID dari Google. Claude adalah merek dagang Anthropic; Gemini milik Google; ChatGPT milik OpenAI; OpenRouter, Groq, DeepSeek, dan Mistral milik perusahaannya masing-masing. Cumulus tidak memiliki hubungan dengan satu pun dari mereka.

8. Melaporkan konten
Jika sebuah jawaban atau gambar menyinggung atau tidak pantas, ketuk bendera kecil 🚩 di bawahnya untuk melaporkannya.

9. Tanpa jaminan
Cumulus disediakan "apa adanya". Sejauh diizinkan oleh hukum, kami tidak bertanggung jawab atas kerugian yang timbul dari penggunaan konten yang dibuat oleh AI.
""".trim(),
        "vi" to """
Khi sử dụng Cumulus, bạn đồng ý với các điều khoản này.

1. AI có thể sai
Các câu trả lời, hình ảnh, giọng nói và video do trí tuệ nhân tạo tạo ra và có thể có lỗi, lỗi thời hoặc không chính xác. Chúng không thay thế ý kiến của chuyên gia (bác sĩ, luật sư, cố vấn tài chính hoặc người khác). Hãy kiểm tra thông tin quan trọng trước khi sử dụng.

2. Trách nhiệm của bạn
Bạn chịu trách nhiệm về những gì bạn yêu cầu và cách bạn sử dụng những gì ứng dụng tạo ra. Không dùng Cumulus cho bất cứ việc gì bất hợp pháp hoặc để gây hại cho người khác.

3. Cách dùng bị cấm đối với AI hình ảnh
Các AI tạo và chỉnh sửa hình ảnh trên điện thoại (Stable Diffusion 1.5 của Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 và ControlNet) được sử dụng theo các giấy phép CreativeML OpenRAIL-M, OpenRAIL++ và OpenRAIL. Các giấy phép này cấm những cách dùng sau, và bạn đồng ý không sử dụng chúng:
a) theo bất kỳ cách nào vi phạm luật hoặc quy định trong nước hay quốc tế;
b) để bóc lột, làm hại hoặc cố gắng làm hại trẻ vị thành niên dưới bất kỳ hình thức nào;
c) để tạo hoặc phát tán thông tin sai sự thật có thể kiểm chứng nhằm gây hại cho người khác;
d) để tạo hoặc phát tán dữ liệu cá nhân có thể được dùng để gây hại cho một người;
e) để phỉ báng, hạ thấp hoặc quấy rối người khác;
f) để đưa ra quyết định hoàn toàn tự động ảnh hưởng đến quyền hợp pháp của một người, hoặc tạo ra hay thay đổi các nghĩa vụ ràng buộc;
g) để phân biệt đối xử hoặc gây hại cho cá nhân hay nhóm người dựa trên hành vi xã hội hoặc đặc điểm cá nhân đã biết hay được suy đoán của họ;
h) để lợi dụng điểm yếu của một nhóm do tuổi tác hoặc đặc điểm xã hội, thể chất hay tinh thần, nhằm làm thay đổi hành vi của họ và gây ra, hoặc có thể gây ra, tổn hại về thể chất hay tâm lý;
i) để phân biệt đối xử với cá nhân hay nhóm người dựa trên các đặc điểm hoặc nhóm được pháp luật bảo vệ;
j) để đưa ra lời khuyên y tế hoặc diễn giải kết quả y tế;
k) để tạo hoặc phát tán thông tin dùng cho tư pháp, thực thi pháp luật hoặc thủ tục nhập cư hay tị nạn, chẳng hạn như dự đoán ai đó sẽ phạm tội gian lận hoặc tội phạm.
Những hạn chế này cũng áp dụng cho các hình ảnh bạn tạo ra bằng chúng và cho bất kỳ ai bạn chia sẻ. Giấy phép đầy đủ: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. Nội dung không được phép
Cumulus không tạo nội dung tình dục hay khỏa thân, và không bao giờ tạo nội dung tình dục hóa trẻ vị thành niên: những yêu cầu đó sẽ bị chặn. Bạn cũng không được dùng ứng dụng để mạo danh người khác, tạo hình ảnh gây hiểu lầm về người thật khi chưa có sự cho phép của họ, hoặc tạo nội dung cổ xúy thù hận hay bạo lực.

5. Giọng nói
Chỉ ghi âm hoặc tải lên giọng nói của chính bạn, hoặc của người đã cho phép bạn. Sao chép giọng nói của một người khi chưa được họ cho phép là bị cấm.

6. Các mô hình bạn tải về
Các mô hình AI bạn tải về hoặc tải lên (GGUF, LiteRT-LM, giọng nói .onnx) thuộc về tác giả của chúng và có giấy phép cùng quy tắc sử dụng riêng mà bạn phải tuân thủ.

7. AI trên đám mây (tùy chọn)
Chỉ được dùng nếu bạn bật nó, với khóa của riêng bạn. Khi đó, tin nhắn, cuộc trò chuyện và ảnh bạn gửi sẽ được chuyển qua internet đến dịch vụ bạn chọn (Claude, Gemini, ChatGPT hoặc dịch vụ khác), dịch vụ đó xử lý chúng theo điều khoản và chính sách quyền riêng tư của mình. Những gì bạn dùng từ dịch vụ đó sẽ được tính phí vào tài khoản của bạn. Video tạo từ một hình ảnh do Gemini Omni của Google thực hiện bằng khóa Gemini của bạn: Cumulus cho bạn biết chi phí và hỏi trước khi tạo; chi phí được tính vào tài khoản Google của bạn và video mang hình mờ vô hình SynthID của Google. Claude là nhãn hiệu của Anthropic; Gemini của Google; ChatGPT của OpenAI; OpenRouter, Groq, DeepSeek và Mistral thuộc các công ty tương ứng. Cumulus không liên quan đến bất kỳ công ty nào trong số đó.

8. Báo cáo nội dung
Nếu một câu trả lời hoặc hình ảnh mang tính xúc phạm hoặc không phù hợp, hãy chạm vào lá cờ nhỏ 🚩 bên dưới để báo cáo.

9. Không bảo đảm
Cumulus được cung cấp "nguyên trạng". Trong phạm vi pháp luật cho phép, chúng tôi không chịu trách nhiệm về thiệt hại phát sinh từ việc sử dụng nội dung do AI tạo ra.
""".trim(),
        "th" to """
เมื่อใช้ Cumulus แสดงว่าคุณยอมรับข้อกำหนดเหล่านี้

1. AI อาจผิดพลาดได้
คำตอบ รูปภาพ เสียง และวิดีโอสร้างขึ้นโดยปัญญาประดิษฐ์ และอาจมีข้อผิดพลาด ล้าสมัย หรือไม่ถูกต้อง สิ่งเหล่านี้ไม่ได้แทนความเห็นของผู้เชี่ยวชาญ (แพทย์ ทนายความ ที่ปรึกษาทางการเงิน หรืออื่น ๆ) โปรดตรวจสอบข้อมูลสำคัญก่อนนำไปใช้

2. ความรับผิดชอบของคุณ
คุณต้องรับผิดชอบต่อสิ่งที่คุณขอ และวิธีที่คุณใช้สิ่งที่แอปสร้างขึ้น ห้ามใช้ Cumulus เพื่อสิ่งผิดกฎหมายหรือเพื่อทำร้ายผู้อื่น

3. การใช้งาน AI สร้างภาพที่ต้องห้าม
AI ที่สร้างและแก้ไขรูปภาพในโทรศัพท์ (Stable Diffusion 1.5 จาก Qualcomm AI Hub, DreamShaper 8 LCM, SDXS-512 และ ControlNet) ใช้งานภายใต้สัญญาอนุญาต CreativeML OpenRAIL-M, OpenRAIL++ และ OpenRAIL สัญญาอนุญาตเหล่านี้ห้ามการใช้งานต่อไปนี้ และคุณยอมรับว่าจะไม่ใช้งาน:
a) ในทางใดก็ตามที่ละเมิดกฎหมายหรือข้อบังคับระดับประเทศหรือระหว่างประเทศ
b) เพื่อแสวงประโยชน์ ทำร้าย หรือพยายามทำร้ายผู้เยาว์ไม่ว่าในรูปแบบใด
c) เพื่อสร้างหรือเผยแพร่ข้อมูลที่พิสูจน์ได้ว่าเป็นเท็จโดยมีเจตนาทำร้ายผู้อื่น
d) เพื่อสร้างหรือเผยแพร่ข้อมูลส่วนบุคคลที่อาจถูกใช้ทำร้ายบุคคลหนึ่ง
e) เพื่อหมิ่นประมาท ดูหมิ่น หรือคุกคามผู้อื่น
f) เพื่อตัดสินใจแบบอัตโนมัติทั้งหมดที่กระทบต่อสิทธิตามกฎหมายของบุคคล หรือสร้างหรือเปลี่ยนแปลงภาระผูกพันที่บังคับใช้ได้
g) เพื่อเลือกปฏิบัติหรือทำร้ายบุคคลหรือกลุ่มคนเพราะพฤติกรรมทางสังคม หรือลักษณะส่วนบุคคลที่ทราบหรือคาดว่ามี
h) เพื่อฉวยโอกาสจากความเปราะบางของกลุ่มคนเพราะอายุ หรือลักษณะทางสังคม ร่างกาย หรือจิตใจ จนเปลี่ยนพฤติกรรมของพวกเขาและก่อให้เกิด หรืออาจก่อให้เกิด อันตรายทางร่างกายหรือจิตใจ
i) เพื่อเลือกปฏิบัติต่อบุคคลหรือกลุ่มคนตามลักษณะหรือประเภทที่กฎหมายคุ้มครอง
j) เพื่อให้คำแนะนำทางการแพทย์หรือตีความผลทางการแพทย์
k) เพื่อสร้างหรือเผยแพร่ข้อมูลสำหรับกระบวนการยุติธรรม การบังคับใช้กฎหมาย หรือกระบวนการตรวจคนเข้าเมืองหรือขอลี้ภัย เช่น การทำนายว่าใครจะก่อการฉ้อโกงหรืออาชญากรรม
ข้อจำกัดเดียวกันนี้ใช้กับรูปภาพที่คุณสร้างด้วย AI เหล่านี้ และกับทุกคนที่คุณแชร์ให้ สัญญาอนุญาตฉบับเต็ม: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. เนื้อหาที่ไม่อนุญาต
Cumulus ไม่สร้างเนื้อหาทางเพศหรือภาพเปลือย และจะไม่สร้างเนื้อหาที่ทำให้ผู้เยาว์เป็นวัตถุทางเพศเด็ดขาด คำขอเหล่านั้นจะถูกบล็อก นอกจากนี้ คุณต้องไม่ใช้แอปเพื่อแอบอ้างเป็นบุคคลอื่น สร้างภาพที่ทำให้เข้าใจผิดเกี่ยวกับบุคคลจริงโดยไม่ได้รับอนุญาต หรือสร้างเนื้อหาที่ส่งเสริมความเกลียดชังหรือความรุนแรง

5. เสียง
บันทึกหรืออัปโหลดเฉพาะเสียงของคุณเอง หรือเสียงของคนที่อนุญาตให้คุณแล้วเท่านั้น การโคลนเสียงของบุคคลโดยไม่ได้รับอนุญาตเป็นสิ่งต้องห้าม

6. โมเดลที่คุณดาวน์โหลด
โมเดล AI ที่คุณดาวน์โหลดหรืออัปโหลด (GGUF, LiteRT-LM, เสียง .onnx) เป็นของผู้สร้าง และมีสัญญาอนุญาตและกฎการใช้งานของตัวเอง ซึ่งคุณต้องปฏิบัติตาม

7. AI บนคลาวด์ (ไม่บังคับ)
จะใช้ก็ต่อเมื่อคุณเปิดใช้งานและใช้คีย์ของคุณเอง ในกรณีนั้น ข้อความ บทสนทนา และรูปภาพที่คุณส่งจะถูกส่งผ่านอินเทอร์เน็ตไปยังบริการที่คุณเลือก (Claude, Gemini, ChatGPT หรืออื่น ๆ) ซึ่งจะประมวลผลตามข้อกำหนดและนโยบายความเป็นส่วนตัวของบริการนั้น ค่าใช้จ่ายในการใช้บริการนั้นจะเรียกเก็บจากบัญชีของคุณ วิดีโอที่สร้างจากรูปภาพจะสร้างโดย Gemini Omni ของ Google ด้วยคีย์ Gemini ของคุณ: Cumulus จะบอกค่าใช้จ่ายและถามคุณก่อนสร้าง ค่าใช้จ่ายจะเรียกเก็บจากบัญชี Google ของคุณ และวิดีโอจะมีลายน้ำที่มองไม่เห็น SynthID ของ Google Claude เป็นเครื่องหมายการค้าของ Anthropic; Gemini ของ Google; ChatGPT ของ OpenAI; OpenRouter, Groq, DeepSeek และ Mistral ของบริษัทนั้น ๆ Cumulus ไม่มีความเกี่ยวข้องกับบริษัทใดเลย

8. รายงานเนื้อหา
หากคำตอบหรือรูปภาพใดไม่เหมาะสมหรือก้าวร้าว ให้แตะธงเล็ก 🚩 ที่อยู่ด้านล่างเพื่อรายงาน

9. ไม่มีการรับประกัน
Cumulus ให้บริการ "ตามสภาพ" ภายในขอบเขตที่กฎหมายอนุญาต เราไม่รับผิดชอบต่อความเสียหายที่เกิดจากการใช้เนื้อหาที่ AI สร้างขึ้น
""".trim(),
        "ar" to """
باستخدامك Cumulus فإنك توافق على هذه الشروط.

1. قد يخطئ الذكاء الاصطناعي
الإجابات والصور والأصوات ومقاطع الفيديو يصنعها ذكاء اصطناعي، وقد تحتوي على أخطاء أو تكون قديمة أو غير دقيقة. وهي لا تغني عن رأي المختص (طبيب أو محامٍ أو مستشار مالي أو غيرهم). راجع المعلومات المهمة قبل استخدامها.

2. مسؤوليتك
أنت مسؤول عما تطلبه وعن طريقة استخدامك لما يصنعه التطبيق. لا تستخدم Cumulus لأي أمر غير قانوني أو لإيذاء الآخرين.

3. الاستخدام المحظور لنماذج الصور
نماذج الذكاء الاصطناعي التي تنشئ الصور وتعدّلها على الهاتف (Stable Diffusion 1.5 من Qualcomm AI Hub وDreamShaper 8 LCM وSDXS-512 وControlNet) تُستخدم وفق تراخيص CreativeML OpenRAIL-M وOpenRAIL++ وOpenRAIL. وهذه التراخيص تحظر الاستخدامات التالية، وأنت توافق على ألا تستخدمها:
a) بأي طريقة تخالف القوانين أو اللوائح الوطنية أو الدولية؛
b) لاستغلال القاصرين أو إيذائهم أو محاولة إيذائهم بأي شكل؛
c) لإنشاء أو نشر معلومات ثبت أنها كاذبة بقصد الإضرار بالآخرين؛
d) لإنشاء أو نشر بيانات شخصية يمكن استخدامها لإيذاء شخص ما؛
e) للتشهير بالآخرين أو الاستهانة بهم أو مضايقتهم؛
f) لاتخاذ قرارات آلية بالكامل تؤثر في الحقوق القانونية لشخص ما، أو تنشئ التزامات ملزمة أو تغيّرها؛
g) للتمييز ضد أفراد أو جماعات أو إيذائهم بسبب سلوكهم الاجتماعي أو صفاتهم الشخصية المعروفة أو المفترضة؛
h) لاستغلال نقاط ضعف جماعة ما بسبب العمر أو الصفات الاجتماعية أو الجسدية أو العقلية، بحيث يتغير سلوكها بطريقة تسبب أو قد تسبب ضررًا جسديًا أو نفسيًا؛
i) للتمييز ضد أفراد أو جماعات على أساس صفات أو فئات يحميها القانون؛
j) لتقديم نصائح طبية أو تفسير نتائج طبية؛
k) لإنشاء أو نشر معلومات مخصصة لإقامة العدل أو إنفاذ القانون أو إجراءات الهجرة أو اللجوء، مثل التنبؤ بأن شخصًا ما سيرتكب احتيالًا أو جريمة.
تنطبق هذه القيود نفسها على الصور التي تنشئها بها وعلى كل من تشاركها معه. الترخيص الكامل: https://huggingface.co/spaces/CompVis/stable-diffusion-license

4. المحتوى غير المسموح
لا ينشئ Cumulus محتوى جنسيًا أو صور عري، ولا ينشئ أبدًا محتوى يضفي طابعًا جنسيًا على القاصرين: يتم حظر هذه الطلبات. كما يجب ألا تستخدمه لانتحال شخصية شخص آخر، أو لإنشاء صور مضللة لأشخاص حقيقيين دون إذنهم، أو لإنشاء محتوى يروّج للكراهية أو العنف.

5. الأصوات
سجّل أو ارفع صوتك أنت فقط، أو صوت شخص أعطاك الإذن. يُحظر استنساخ صوت شخص دون إذنه.

6. النماذج التي تنزّلها
نماذج الذكاء الاصطناعي التي تنزّلها أو ترفعها (GGUF وLiteRT-LM وأصوات ‎.onnx) مملوكة لمؤلفيها، ولها تراخيصها وقواعد استخدامها الخاصة، ويجب عليك الالتزام بها.

7. الذكاء الاصطناعي السحابي (اختياري)
لا يُستخدم إلا إذا فعّلته، وبمفتاحك الخاص. وعندها تُرسَل رسائلك والمحادثة والصور التي ترسلها عبر الإنترنت إلى الخدمة التي تختارها (Claude أو Gemini أو ChatGPT أو غيرها)، والتي تعالجها وفق شروطها وسياسة الخصوصية الخاصة بها. ويُحتسب ما تستخدمه من تلك الخدمة على حسابك. أما مقاطع الفيديو التي تُنشأ من صورة فيصنعها Gemini Omni من Google باستخدام مفتاح Gemini الخاص بك: يخبرك Cumulus بالتكلفة ويسألك قبل إنشائها، وتُحتسب على حسابك في Google، وتحمل العلامة المائية غير المرئية SynthID من Google. Claude علامة تجارية لشركة Anthropic، وGemini لشركة Google، وChatGPT لشركة OpenAI، وOpenRouter وGroq وDeepSeek وMistral لشركاتها. ولا تربط Cumulus أي علاقة بأي منها.

8. الإبلاغ عن المحتوى
إذا كانت إجابة أو صورة مسيئة أو غير لائقة، فاضغط على العلم الصغير 🚩 الموجود أسفلها للإبلاغ عنها.

9. بلا ضمانات
يُقدَّم Cumulus «كما هو». وفي الحدود التي يسمح بها القانون، لا نتحمل المسؤولية عن الأضرار الناتجة عن استخدام المحتوى الذي ينشئه الذكاء الاصطناعي.
""".trim()
    )

    private val CREDITS: Map<String, String> = mapOf(
        "en" to """
Cumulus uses these pieces of free software and these AI models. Thanks to their authors!

AI ENGINES
• llama.cpp and ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, subject to Qualcomm's terms of use; includes Qualcomm's QAIRT/QNN libraries
• LiteRT and LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: pronunciation data for the voices, downloaded separately · GPL-3.0

IMAGE MODELS
• Stable Diffusion 1.5 for the NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

LIBRARIES
• AndroidX, Material Components, Kotlin and kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (translator, language, text reader, faces and cutout) · Google APIs Terms
• LAME (The LAME Project): MP3 encoder for joining songs · LGPL 2.0 or later. It ships as a separate library (libcumulus_lame.so) and can be replaced; source code: https://lame.sourceforge.io

CLOUD SERVICES (optional, with your key)
Claude is a trademark of Anthropic; Gemini, of Google; ChatGPT, of OpenAI; OpenRouter, Groq, DeepSeek and Mistral, of their respective companies. Cumulus only connects to them with each user's own key and is not affiliated with any of those companies.

Apache 2.0 License: https://www.apache.org/licenses/LICENSE-2.0
MIT License: https://opensource.org/license/mit
LGPL 2.0 License: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
CreativeML OpenRAIL-M License: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "ru" to """
Cumulus использует это свободное программное обеспечение и эти ИИ-модели. Спасибо их авторам!

ДВИЖКИ ИИ
• llama.cpp и ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, с учётом условий использования Qualcomm; включает библиотеки Qualcomm QAIRT/QNN
• LiteRT и LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: данные произношения для голосов, скачиваются отдельно · GPL-3.0

МОДЕЛИ ИЗОБРАЖЕНИЙ
• Stable Diffusion 1.5 для NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

БИБЛИОТЕКИ
• AndroidX, Material Components, Kotlin и kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (переводчик, определение языка, распознавание текста, лица и вырезание фона) · Условия API Google
• LAME (The LAME Project): MP3-кодировщик для объединения песен · LGPL 2.0 или новее. Поставляется отдельной библиотекой (libcumulus_lame.so), которую можно заменить; исходный код: https://lame.sourceforge.io

ОБЛАЧНЫЕ СЕРВИСЫ (по желанию, с вашим ключом)
Claude — товарный знак Anthropic; Gemini — Google; ChatGPT — OpenAI; OpenRouter, Groq, DeepSeek и Mistral — соответствующих компаний. Cumulus подключается к ним только с ключом каждого пользователя и не связан ни с одной из этих компаний.

Лицензия Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
Лицензия MIT: https://opensource.org/license/mit
Лицензия LGPL 2.0: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
Лицензия CreativeML OpenRAIL-M: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "zh" to """
Cumulus 使用了以下自由软件和 AI 模型。感谢它们的作者！

AI 引擎
• llama.cpp 和 ggml（The ggml authors）· MIT
• stable-diffusion.cpp（leejet）· MIT
• GenieX（Qualcomm）· BSD 3-Clause，受 Qualcomm 使用条款约束；包含 Qualcomm 的 QAIRT/QNN 库
• LiteRT 和 LiteRT-LM（Google）· Apache 2.0
• sherpa-onnx（k2-fsa）· Apache 2.0
• ONNX Runtime（Microsoft）· MIT
• espeak-ng：语音的发音数据，单独下载 · GPL-3.0

图像模型
• 适用于 NPU 的 Stable Diffusion 1.5（Qualcomm AI Hub）· CreativeML OpenRAIL-M
• DreamShaper 8 LCM（Lykon）· CreativeML OpenRAIL-M
• SDXS-512（IDKiro）· OpenRAIL++
• ControlNet Canny v1.1（lllyasviel）· OpenRAIL
• TAESD（Ollin Boer Bohan，madebyollin）· MIT
• lbpcascade_animeface（nagadomi）· MIT

库
• AndroidX、Material Components、Kotlin 和 kotlinx.coroutines · Apache 2.0
• OkHttp（Square）· Apache 2.0
• Gson（Google）· Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android（Tom Roush）· Apache 2.0
• Google ML Kit（翻译、语言识别、文字识别、人脸和抠图）· Google API 条款
• LAME（The LAME Project）：用于合并歌曲的 MP3 编码器 · LGPL 2.0 或更高版本。作为独立库（libcumulus_lame.so）提供，可以替换；源代码：https://lame.sourceforge.io

云端服务（可选，使用你的密钥）
Claude 是 Anthropic 的商标；Gemini 是 Google 的商标；ChatGPT 是 OpenAI 的商标；OpenRouter、Groq、DeepSeek 和 Mistral 属于其各自的公司。Cumulus 仅使用每位用户自己的密钥连接这些服务，与这些公司均无关联。

Apache 2.0 许可证：https://www.apache.org/licenses/LICENSE-2.0
MIT 许可证：https://opensource.org/license/mit
LGPL 2.0 许可证：https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
CreativeML OpenRAIL-M 许可证：https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "ko" to """
Cumulus는 다음 자유 소프트웨어와 AI 모델을 사용합니다. 제작자분들께 감사드립니다!

AI 엔진
• llama.cpp 및 ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, Qualcomm 이용 약관 적용, Qualcomm의 QAIRT/QNN 라이브러리 포함
• LiteRT 및 LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: 음성의 발음 데이터, 별도로 다운로드 · GPL-3.0

이미지 모델
• NPU용 Stable Diffusion 1.5 (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

라이브러리
• AndroidX, Material Components, Kotlin 및 kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (번역, 언어 감지, 텍스트 인식, 얼굴, 누끼) · Google API 약관
• LAME (The LAME Project): 노래를 합치는 MP3 인코더 · LGPL 2.0 이상. 별도 라이브러리(libcumulus_lame.so)로 포함되어 있으며 교체할 수 있습니다. 소스 코드: https://lame.sourceforge.io

클라우드 서비스(선택, 사용자 키로 사용)
Claude는 Anthropic의 상표, Gemini는 Google의 상표, ChatGPT는 OpenAI의 상표이며, OpenRouter, Groq, DeepSeek, Mistral은 각 회사의 상표입니다. Cumulus는 각 사용자의 키로만 이들 서비스에 연결하며, 이 회사들 중 어느 곳과도 관련이 없습니다.

Apache 2.0 라이선스: https://www.apache.org/licenses/LICENSE-2.0
MIT 라이선스: https://opensource.org/license/mit
LGPL 2.0 라이선스: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
CreativeML OpenRAIL-M 라이선스: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "ja" to """
Cumulus は以下のフリーソフトウェアと AI モデルを使用しています。作者の皆さんに感謝します！

AI エンジン
• llama.cpp と ggml（The ggml authors）· MIT
• stable-diffusion.cpp（leejet）· MIT
• GenieX（Qualcomm）· BSD 3-Clause、Qualcomm の利用規約に従います。Qualcomm の QAIRT/QNN ライブラリを含みます
• LiteRT と LiteRT-LM（Google）· Apache 2.0
• sherpa-onnx（k2-fsa）· Apache 2.0
• ONNX Runtime（Microsoft）· MIT
• espeak-ng：音声の発音データ、別途ダウンロード · GPL-3.0

画像モデル
• NPU 用 Stable Diffusion 1.5（Qualcomm AI Hub）· CreativeML OpenRAIL-M
• DreamShaper 8 LCM（Lykon）· CreativeML OpenRAIL-M
• SDXS-512（IDKiro）· OpenRAIL++
• ControlNet Canny v1.1（lllyasviel）· OpenRAIL
• TAESD（Ollin Boer Bohan、madebyollin）· MIT
• lbpcascade_animeface（nagadomi）· MIT

ライブラリ
• AndroidX、Material Components、Kotlin、kotlinx.coroutines · Apache 2.0
• OkHttp（Square）· Apache 2.0
• Gson（Google）· Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android（Tom Roush）· Apache 2.0
• Google ML Kit（翻訳、言語判定、文字認識、顔、切り抜き）· Google API 利用規約
• LAME（The LAME Project）：曲をつなげるための MP3 エンコーダー · LGPL 2.0 以降。別のライブラリ（libcumulus_lame.so）として含まれており、置き換え可能です。ソースコード：https://lame.sourceforge.io

クラウドサービス（任意、あなたのキーで使用）
Claude は Anthropic の商標、Gemini は Google の商標、ChatGPT は OpenAI の商標、OpenRouter、Groq、DeepSeek、Mistral はそれぞれの企業の商標です。Cumulus は各ユーザー自身のキーでのみこれらに接続し、これらの企業のいずれとも関係がありません。

Apache 2.0 ライセンス：https://www.apache.org/licenses/LICENSE-2.0
MIT ライセンス：https://opensource.org/license/mit
LGPL 2.0 ライセンス：https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
CreativeML OpenRAIL-M ライセンス：https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "pt" to """
O Cumulus usa estas peças de software livre e estes modelos de IA. Obrigado aos seus autores!

MOTORES DE IA
• llama.cpp e ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, sujeito aos termos de uso da Qualcomm; inclui as bibliotecas QAIRT/QNN da Qualcomm
• LiteRT e LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: dados de pronúncia das vozes, baixados à parte · GPL-3.0

MODELOS DE IMAGENS
• Stable Diffusion 1.5 para a NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

BIBLIOTECAS
• AndroidX, Material Components, Kotlin e kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (tradutor, idioma, leitor de texto, rostos e recorte) · Termos das APIs do Google
• LAME (The LAME Project): codificador MP3 para juntar músicas · LGPL 2.0 ou posterior. Vai como biblioteca separada (libcumulus_lame.so) e pode ser substituída; código-fonte: https://lame.sourceforge.io

SERVIÇOS NA NUVEM (opcionais, com a sua chave)
Claude é uma marca da Anthropic; Gemini, do Google; ChatGPT, da OpenAI; OpenRouter, Groq, DeepSeek e Mistral, de suas respectivas empresas. O Cumulus só se conecta a eles com a chave de cada usuário e não tem relação com nenhuma dessas empresas.

Licença Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
Licença MIT: https://opensource.org/license/mit
Licença LGPL 2.0: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
Licença CreativeML OpenRAIL-M: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "de" to """
Cumulus nutzt diese freie Software und diese KI-Modelle. Danke an ihre Urheber!

KI-ENGINES
• llama.cpp und ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, vorbehaltlich der Nutzungsbedingungen von Qualcomm; enthält die QAIRT/QNN-Bibliotheken von Qualcomm
• LiteRT und LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: Aussprachedaten der Stimmen, werden separat heruntergeladen · GPL-3.0

BILDMODELLE
• Stable Diffusion 1.5 für die NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

BIBLIOTHEKEN
• AndroidX, Material Components, Kotlin und kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (Übersetzer, Sprache, Texterkennung, Gesichter und Freistellen) · Nutzungsbedingungen der Google APIs
• LAME (The LAME Project): MP3-Encoder zum Zusammenfügen von Liedern · LGPL 2.0 oder neuer. Wird als separate Bibliothek (libcumulus_lame.so) mitgeliefert und kann ersetzt werden; Quellcode: https://lame.sourceforge.io

CLOUD-DIENSTE (optional, mit deinem Schlüssel)
Claude ist eine Marke von Anthropic; Gemini von Google; ChatGPT von OpenAI; OpenRouter, Groq, DeepSeek und Mistral von ihren jeweiligen Unternehmen. Cumulus verbindet sich nur mit dem Schlüssel des jeweiligen Nutzers mit ihnen und steht mit keinem dieser Unternehmen in Verbindung.

Apache-2.0-Lizenz: https://www.apache.org/licenses/LICENSE-2.0
MIT-Lizenz: https://opensource.org/license/mit
LGPL-2.0-Lizenz: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
CreativeML-OpenRAIL-M-Lizenz: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "fr" to """
Cumulus utilise ces logiciels libres et ces modèles d'IA. Merci à leurs auteurs !

MOTEURS D'IA
• llama.cpp et ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, soumis aux conditions d'utilisation de Qualcomm ; inclut les bibliothèques QAIRT/QNN de Qualcomm
• LiteRT et LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng : données de prononciation des voix, téléchargées séparément · GPL-3.0

MODÈLES D'IMAGES
• Stable Diffusion 1.5 pour le NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

BIBLIOTHÈQUES
• AndroidX, Material Components, Kotlin et kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (traducteur, langue, lecteur de texte, visages et détourage) · Conditions des API Google
• LAME (The LAME Project) : encodeur MP3 pour assembler des chansons · LGPL 2.0 ou ultérieure. Fourni comme bibliothèque séparée (libcumulus_lame.so) et remplaçable ; code source : https://lame.sourceforge.io

SERVICES CLOUD (facultatifs, avec votre clé)
Claude est une marque d'Anthropic ; Gemini, de Google ; ChatGPT, d'OpenAI ; OpenRouter, Groq, DeepSeek et Mistral, de leurs entreprises respectives. Cumulus s'y connecte uniquement avec la clé de chaque utilisateur et n'a aucun lien avec ces entreprises.

Licence Apache 2.0 : https://www.apache.org/licenses/LICENSE-2.0
Licence MIT : https://opensource.org/license/mit
Licence LGPL 2.0 : https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
Licence CreativeML OpenRAIL-M : https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "it" to """
Cumulus usa questi software liberi e questi modelli di IA. Grazie ai loro autori!

MOTORI DI IA
• llama.cpp e ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, soggetto ai termini d'uso di Qualcomm; include le librerie QAIRT/QNN di Qualcomm
• LiteRT e LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: dati di pronuncia delle voci, scaricati a parte · GPL-3.0

MODELLI DI IMMAGINI
• Stable Diffusion 1.5 per la NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

LIBRERIE
• AndroidX, Material Components, Kotlin e kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (traduttore, lingua, lettore di testo, volti e scontorno) · Termini delle API di Google
• LAME (The LAME Project): codificatore MP3 per unire canzoni · LGPL 2.0 o successiva. È inclusa come libreria separata (libcumulus_lame.so) e si può sostituire; codice sorgente: https://lame.sourceforge.io

SERVIZI NEL CLOUD (facoltativi, con la tua chiave)
Claude è un marchio di Anthropic; Gemini, di Google; ChatGPT, di OpenAI; OpenRouter, Groq, DeepSeek e Mistral, delle rispettive aziende. Cumulus si collega a essi solo con la chiave di ciascun utente e non ha alcun legame con nessuna di queste aziende.

Licenza Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
Licenza MIT: https://opensource.org/license/mit
Licenza LGPL 2.0: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
Licenza CreativeML OpenRAIL-M: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "id" to """
Cumulus menggunakan perangkat lunak bebas dan model AI berikut. Terima kasih kepada para pembuatnya!

MESIN AI
• llama.cpp dan ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, tunduk pada ketentuan penggunaan Qualcomm; termasuk pustaka QAIRT/QNN dari Qualcomm
• LiteRT dan LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: data pelafalan untuk suara, diunduh terpisah · GPL-3.0

MODEL GAMBAR
• Stable Diffusion 1.5 untuk NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

PUSTAKA
• AndroidX, Material Components, Kotlin, dan kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (penerjemah, deteksi bahasa, pembaca teks, wajah, dan pemotongan) · Ketentuan API Google
• LAME (The LAME Project): encoder MP3 untuk menggabungkan lagu · LGPL 2.0 atau lebih baru. Disertakan sebagai pustaka terpisah (libcumulus_lame.so) dan dapat diganti; kode sumber: https://lame.sourceforge.io

LAYANAN CLOUD (opsional, dengan kuncimu)
Claude adalah merek dagang Anthropic; Gemini milik Google; ChatGPT milik OpenAI; OpenRouter, Groq, DeepSeek, dan Mistral milik perusahaannya masing-masing. Cumulus hanya terhubung ke layanan tersebut dengan kunci milik setiap pengguna dan tidak memiliki hubungan dengan satu pun dari perusahaan itu.

Lisensi Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
Lisensi MIT: https://opensource.org/license/mit
Lisensi LGPL 2.0: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
Lisensi CreativeML OpenRAIL-M: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "vi" to """
Cumulus sử dụng các phần mềm tự do và mô hình AI sau. Cảm ơn các tác giả!

CÔNG CỤ AI
• llama.cpp và ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause, tuân theo điều khoản sử dụng của Qualcomm; bao gồm thư viện QAIRT/QNN của Qualcomm
• LiteRT và LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: dữ liệu phát âm cho giọng nói, tải về riêng · GPL-3.0

MÔ HÌNH HÌNH ẢNH
• Stable Diffusion 1.5 cho NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

THƯ VIỆN
• AndroidX, Material Components, Kotlin và kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (dịch, nhận diện ngôn ngữ, đọc chữ, khuôn mặt và tách nền) · Điều khoản API của Google
• LAME (The LAME Project): bộ mã hóa MP3 để ghép bài hát · LGPL 2.0 trở lên. Được kèm theo dưới dạng thư viện riêng (libcumulus_lame.so) và có thể thay thế; mã nguồn: https://lame.sourceforge.io

DỊCH VỤ ĐÁM MÂY (tùy chọn, với khóa của bạn)
Claude là nhãn hiệu của Anthropic; Gemini của Google; ChatGPT của OpenAI; OpenRouter, Groq, DeepSeek và Mistral thuộc các công ty tương ứng. Cumulus chỉ kết nối với chúng bằng khóa của từng người dùng và không liên quan đến bất kỳ công ty nào trong số đó.

Giấy phép Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
Giấy phép MIT: https://opensource.org/license/mit
Giấy phép LGPL 2.0: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
Giấy phép CreativeML OpenRAIL-M: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "th" to """
Cumulus ใช้ซอฟต์แวร์เสรีและโมเดล AI เหล่านี้ ขอขอบคุณผู้สร้างทุกท่าน!

เอนจิน AI
• llama.cpp และ ggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause ภายใต้ข้อกำหนดการใช้งานของ Qualcomm; รวมไลบรารี QAIRT/QNN ของ Qualcomm
• LiteRT และ LiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: ข้อมูลการออกเสียงของเสียงพูด ดาวน์โหลดแยก · GPL-3.0

โมเดลรูปภาพ
• Stable Diffusion 1.5 สำหรับ NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

ไลบรารี
• AndroidX, Material Components, Kotlin และ kotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (แปลภาษา ตรวจจับภาษา อ่านข้อความ ใบหน้า และตัดพื้นหลัง) · ข้อกำหนดของ Google API
• LAME (The LAME Project): ตัวเข้ารหัส MP3 สำหรับรวมเพลง · LGPL 2.0 หรือใหม่กว่า มาเป็นไลบรารีแยก (libcumulus_lame.so) และเปลี่ยนแทนได้; ซอร์สโค้ด: https://lame.sourceforge.io

บริการคลาวด์ (ไม่บังคับ ใช้คีย์ของคุณ)
Claude เป็นเครื่องหมายการค้าของ Anthropic; Gemini ของ Google; ChatGPT ของ OpenAI; OpenRouter, Groq, DeepSeek และ Mistral ของบริษัทนั้น ๆ Cumulus เชื่อมต่อกับบริการเหล่านี้ด้วยคีย์ของผู้ใช้แต่ละคนเท่านั้น และไม่มีความเกี่ยวข้องกับบริษัทใดเลย

สัญญาอนุญาต Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
สัญญาอนุญาต MIT: https://opensource.org/license/mit
สัญญาอนุญาต LGPL 2.0: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
สัญญาอนุญาต CreativeML OpenRAIL-M: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim(),
        "ar" to """
يستخدم Cumulus هذه البرمجيات الحرة ونماذج الذكاء الاصطناعي التالية. شكرًا لمؤلفيها!

محركات الذكاء الاصطناعي
• llama.cpp وggml (The ggml authors) · MIT
• stable-diffusion.cpp (leejet) · MIT
• GenieX (Qualcomm) · BSD 3-Clause، مع الخضوع لشروط استخدام Qualcomm؛ ويتضمن مكتبات QAIRT/QNN من Qualcomm
• LiteRT وLiteRT-LM (Google) · Apache 2.0
• sherpa-onnx (k2-fsa) · Apache 2.0
• ONNX Runtime (Microsoft) · MIT
• espeak-ng: بيانات نطق الأصوات، تُنزَّل بشكل منفصل · GPL-3.0

نماذج الصور
• Stable Diffusion 1.5 لوحدة NPU (Qualcomm AI Hub) · CreativeML OpenRAIL-M
• DreamShaper 8 LCM (Lykon) · CreativeML OpenRAIL-M
• SDXS-512 (IDKiro) · OpenRAIL++
• ControlNet Canny v1.1 (lllyasviel) · OpenRAIL
• TAESD (Ollin Boer Bohan, madebyollin) · MIT
• lbpcascade_animeface (nagadomi) · MIT

المكتبات
• AndroidX وMaterial Components وKotlin وkotlinx.coroutines · Apache 2.0
• OkHttp (Square) · Apache 2.0
• Gson (Google) · Apache 2.0
• Apache Commons Compress · Apache 2.0
• PdfBox-Android (Tom Roush) · Apache 2.0
• Google ML Kit (الترجمة وتحديد اللغة وقراءة النصوص والوجوه وقص الخلفية) · شروط واجهات Google البرمجية
• LAME (The LAME Project): مُرمِّز MP3 لدمج الأغاني · LGPL 2.0 أو أحدث. يأتي كمكتبة منفصلة (libcumulus_lame.so) ويمكن استبداله؛ الشيفرة المصدرية: https://lame.sourceforge.io

الخدمات السحابية (اختيارية، بمفتاحك)
Claude علامة تجارية لشركة Anthropic، وGemini لشركة Google، وChatGPT لشركة OpenAI، وOpenRouter وGroq وDeepSeek وMistral لشركاتها. ولا يتصل Cumulus بها إلا بمفتاح كل مستخدم، ولا تربطه أي علاقة بأي من هذه الشركات.

ترخيص Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0
ترخيص MIT: https://opensource.org/license/mit
ترخيص LGPL 2.0: https://www.gnu.org/licenses/old-licenses/lgpl-2.0.html
ترخيص CreativeML OpenRAIL-M: https://huggingface.co/spaces/CompVis/stable-diffusion-license
""".trim()
    )
}
