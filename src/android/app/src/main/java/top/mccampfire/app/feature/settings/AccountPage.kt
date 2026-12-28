package top.mccampfire.app.feature.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.*
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.mccampfire.app.R
import top.mccampfire.app.data.AccountService
import top.mccampfire.app.feature.forum.LevelBlock
import top.mccampfire.app.feature.friends.LoadFailed
import top.mccampfire.app.ui.motion.FadeOver
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.Swap

internal enum class AuthSheet(val action: String, val title: Int) {
    SignIn("login", R.string.account_sign_in_section),
    Register("register", R.string.account_register_title),
    Reset("reset", R.string.account_reset_title),
}

/** The sheet shown first: registration until an account has been used on this device. */
internal fun firstAuthSheet(context: Context) =
    if (AccountService.wasUsed(context)) AuthSheet.SignIn else AuthSheet.Register

@Composable
internal fun ProfileHeader(name: String?, avatar: String?, level: Int, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        FadeOver(avatar, Modifier.size(72.dp)) { ProfileAvatar(it) }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FadingText(name ?: stringResource(R.string.account_signed_out), Modifier.weight(1f, fill = false)) {
                    Text(
                        text = it,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ZeroTheme.colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (name != null) LevelBlock(level)
            }
            FadingText(subtitle) {
                Text(
                    text = it,
                    fontSize = 14.sp,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_down), null,
            Modifier.size(18.dp).rotate(-90f), tint = ZeroTheme.colors.contentMuted,
        )
    }
}

/** The account picture when signed in, a person icon when signed out. */
@Composable
private fun ProfileAvatar(avatar: String?, modifier: Modifier = Modifier) {
    if (avatar != null) {
        Avatar(avatar, modifier)
        return
    }
    Box(
        modifier = modifier.clip(CircleShape).background(ZeroTheme.colors.content.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.account_profile),
            contentDescription = null,
            tint = ZeroTheme.colors.contentMuted,
            modifier = Modifier.size(34.dp),
        )
    }
}

/** Body of a panel: scrolls, with the buttons below kept above the keyboard. */
@Composable
private fun SheetBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding(),
        content = {
            content()
            Spacer(Modifier.height(12.dp))
        },
    )
}

/** Password field: hidden by default, with a button at the end to show it. */
@Composable
internal fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    imeAction: ImeAction,
    onDone: () -> Unit = {},
) {
    var revealed by remember { mutableStateOf(false) }
    AccountInput(
        value = value,
        onValueChange = { onValueChange(it.take(128)) },
        label = label,
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            IconButton(
                onClick = { revealed = !revealed },
                minWidth = 36.dp,
                minHeight = 36.dp,
                modifier = Modifier.padding(end = 8.dp),
            ) {
                FadeOver(revealed) { shown ->
                    Icon(
                        painter = painterResource(if (shown) R.drawable.account_hide else R.drawable.account_show),
                        contentDescription = stringResource(if (shown) R.string.account_hide else R.string.account_show),
                        tint = ZeroTheme.colors.contentMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SignInSheet(
    onDismiss: () -> Unit,
    onSwitch: (AuthSheet) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var signingIn by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun close(action: () -> Unit) {
        if (afterClose == null) afterClose = action
    }
    AccountWindow(
        show = afterClose == null,
        onDismissRequest = { close(onDismiss) },
        onDismissFinished = { afterClose?.invoke() ?: onDismiss() },
        title = stringResource(R.string.account_sign_in_section),
        allowDismiss = !signingIn,
    ) {
        // The input state lives in the panel content, next to its fields.
        var account by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        val ready = account.isNotBlank() && password.isNotEmpty()

        fun signIn() {
            if (signingIn || !ready) return
            signingIn = true
            error = null
            scope.launch {
                val fields = JSONObject().put("identifier", account.trim()).put("password", password)
                val result = AccountService.request(context.applicationContext, "login", fields)
                if (result.user != null) {
                    close {
                        onDismiss()
                        Toast.makeText(context, if (result.regionChanged) R.string.account_region_changed else R.string.account_signed_in,
                            Toast.LENGTH_LONG).show()
                    }
                } else {
                    signingIn = false
                    val wrong = result.error == "credentials" || result.error == "password"
                    error = resources.getString(when {
                        !wrong -> accountError(result.error.orEmpty())
                        AccountService.wasUsed(context) -> R.string.account_credentials
                        else -> R.string.account_credentials_new
                    })
                }
            }
        }

        SheetBody {
            AccountInput(
                value = account,
                onValueChange = { account = it; error = null },
                label = stringResource(R.string.account_login_label),
                singleLine = true,
                enabled = !signingIn,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            PasswordField(
                value = password,
                onValueChange = { password = it; error = null },
                label = stringResource(R.string.account_password_label),
                enabled = !signingIn,
                imeAction = ImeAction.Done,
                onDone = { signIn() },
            )
            AccountError(error, Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(20.dp))
            AccountButton(
                text = stringResource(if (signingIn) R.string.account_signing_in else R.string.account_login),
                onClick = { signIn() },
                enabled = !signingIn && ready,
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccountButton(
                    text = stringResource(R.string.account_register_entry),
                    onClick = { close { onSwitch(AuthSheet.Register) } },
                    enabled = !signingIn,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
                AccountButton(
                    text = stringResource(R.string.account_forgot),
                    onClick = { close { onSwitch(AuthSheet.Reset) } },
                    enabled = !signingIn,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
            }
            AgreementLine()
        }
    }
}

@Composable
internal fun AccountAuthSheets(sheet: AuthSheet?, onSheetChange: (AuthSheet?) -> Unit) {
    if (sheet == null) return
    key(sheet) {
        if (sheet == AuthSheet.SignIn) {
            SignInSheet(onDismiss = { onSheetChange(null) }, onSwitch = onSheetChange)
        } else {
            AccountSheet(sheet, switch = onSheetChange)
        }
    }
}

/** What the account page currently shows. */
private enum class AccountView { Loading, Profile, SignIn, Retry }

@Composable
internal fun AccountPage(pad: PaddingValues, onSignedOut: () -> Unit) {
    val context = LocalContext.current
    val account by AccountService.current.collectAsState()
    var sheet by remember { mutableStateOf<AuthSheet?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(account == null) }
    LaunchedEffect(retry) {
        loading = account == null
        val result = AccountService.request(context.applicationContext, "me")
        error = result.error
        if (result.regionChanged) Toast.makeText(context, R.string.account_region_changed, Toast.LENGTH_LONG).show()
        loading = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad)) {
        val user = rememberLastNonNull(account)
        val failure = rememberLastNonNull(error)
        val offered = error == null || error == "expired" || error == "banned"
        val view = when {
            account != null -> AccountView.Profile
            loading -> AccountView.Loading
            offered -> AccountView.SignIn
            else -> AccountView.Retry
        }
        Swap(view, Modifier.fillMaxWidth()) { shown ->
            Column {
                when (shown) {
                    AccountView.Profile -> if (user != null) ProfileSection(user, onSignedOut = onSignedOut)
                    AccountView.Loading -> Unit
                    AccountView.SignIn -> {
                        SectionTitle(stringResource(R.string.account_page))
                        ListCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            ArrowPreference(
                                title = stringResource(R.string.account_login),
                                summary = stringResource(R.string.account_login_label),
                                onClick = { sheet = AuthSheet.SignIn },
                            )
                            ArrowPreference(title = stringResource(R.string.account_register_entry), onClick = { sheet = AuthSheet.Register })
                            ArrowPreference(title = stringResource(R.string.account_forgot), onClick = { sheet = AuthSheet.Reset })
                        }
                    }
                    AccountView.Retry -> LoadFailed(failure.orEmpty(), message = accountError(failure.orEmpty())) { retry++ }
                }
            }
        }
        val problem = if (view == AccountView.SignIn) error else null
        AccountError(problem?.let { stringResource(accountError(it)) }, Modifier.padding(horizontal = 12.dp))
        Spacer(Modifier.height(24.dp))
    }
    AccountAuthSheets(sheet, onSheetChange = { sheet = it })
}

/** Seconds left until another email code can be requested. */
@Composable
internal fun rememberCountdown(): MutableIntState {
    val left = remember { mutableIntStateOf(0) }
    LaunchedEffect(left.intValue > 0) {
        while (left.intValue > 0) {
            delay(1000)
            left.intValue--
        }
    }
    return left
}

/** Email code row: the code field and a send button of fixed width. */
@Composable
internal fun CodeRow(
    code: String,
    onCodeChange: (String) -> Unit,
    countdown: Int,
    sendEnabled: Boolean,
    enabled: Boolean,
    imeAction: ImeAction = ImeAction.Next,
    onSend: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AccountInput(
            value = code,
            onValueChange = { value -> onCodeChange(value.filter { it in '0'..'9' }.take(6)) },
            label = stringResource(R.string.account_code_label),
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        AccountButton(
            text = if (countdown > 0) stringResource(R.string.account_resend_in, countdown)
            else stringResource(R.string.account_send_code),
            onClick = onSend,
            enabled = enabled && sendEnabled && countdown == 0,
            primary = false,
            modifier = Modifier.width(132.dp).height(56.dp),
        )
    }
}

internal fun validEmail(email: String) = email.trim().matches(Regex("[^\\s@]+@[^\\s@.]+(\\.[^\\s@.]+)+"))

/** Checks the format of a new password and its repetition; returns the string id of the hint, or 0 when valid. */
internal fun passwordProblem(password: String, confirm: String): Int = when {
    password != confirm -> R.string.account_mismatch
    password.codePointCount(0, password.length) !in 8..64 || password.none { it.isLetter() } ||
        password.none { it in '0'..'9' } -> R.string.account_password
    else -> 0
}

/** Panel for signing up or resetting the password with an email code. */
@Composable
private fun AccountSheet(mode: AuthSheet, switch: (AuthSheet?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val register = mode == AuthSheet.Register
    var busy by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun closeSheet(action: () -> Unit) {
        if (afterClose == null) afterClose = action
    }
    AccountWindow(
        show = afterClose == null,
        title = stringResource(mode.title),
        allowDismiss = !busy,
        onDismissRequest = { closeSheet { switch(null) } },
        onDismissFinished = { afterClose?.invoke() ?: switch(null) },
    ) {
        var handle by remember { mutableStateOf("") }
        var nickname by remember { mutableStateOf("") }
        var avatar by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var error by remember { mutableIntStateOf(0) }
        var siteKey by remember { mutableStateOf("") }
        val countdown = rememberCountdown()
        val ready = password.isNotEmpty() && confirm.isNotEmpty() &&
            if (register) handle.isNotBlank() else email.isNotBlank() && code.length == 6
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) scope.launch {
                busy = true
                val selected = withContext(Dispatchers.IO) { runCatching { encodeAvatar(context, uri) }.getOrNull() }
                if (selected != null) avatar = selected else error = R.string.account_avatar
                busy = false
            }
        }
        fun toast(id: Int) = Toast.makeText(context, id, Toast.LENGTH_LONG).show()
        fun verify() {
            busy = true
            error = 0
            scope.launch {
                val result = AccountService.request(context.applicationContext, "captcha")
                busy = false
                if (result.error != null) error = accountError(result.error) else siteKey = result.siteKey
            }
        }
        fun finish(fields: JSONObject) {
            busy = true
            submitting = true
            error = 0
            scope.launch {
                val result = AccountService.request(context.applicationContext, mode.action, fields.put("password", password))
                if (result.user != null) {
                    closeSheet {
                        switch(null)
                        toast(if (result.regionChanged) R.string.account_region_changed else R.string.account_signed_in)
                    }
                } else {
                    busy = false
                    submitting = false
                    error = accountError(result.error.orEmpty())
                }
            }
        }
        fun sendCode(token: String) {
            busy = true
            scope.launch {
                val fields = JSONObject().put("email", email.trim()).put("captcha", token)
                val result = AccountService.request(context.applicationContext, "reset_code", fields)
                busy = false
                if (result.error != null) error = accountError(result.error)
                else {
                    countdown.intValue = result.resendAfter
                    toast(R.string.account_code_requested)
                }
            }
        }
        fun submit() {
            if (busy || !ready) return
            error = when {
                register && !handle.matches(Regex("[a-z][a-z0-9_]{3,19}")) -> R.string.account_handle
                register && nickname.contains(handle, ignoreCase = true) -> R.string.account_name_private
                !register && !validEmail(email) -> R.string.account_email
                else -> passwordProblem(password, confirm)
            }
            if (error != 0) return
            if (register) verify()
            else finish(JSONObject().put("email", email.trim()).put("code", code))
        }
        if (siteKey.isNotEmpty()) {
            CaptchaDialog(
                siteKey = siteKey,
                action = mode.action,
                onToken = { token ->
                    siteKey = ""
                    if (register) finish(JSONObject().put("handle", handle).put("nickname", nickname).put("avatar", avatar).put("captcha", token))
                    else sendCode(token)
                },
                onDismiss = { siteKey = "" },
            )
        }
        SheetBody {
            if (register) {
                ListCard(Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = stringResource(R.string.account_avatar_title),
                        summary = stringResource(R.string.account_avatar_hint),
                        startAction = { Avatar(avatar, Modifier.size(40.dp)) },
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !busy,
                    )
                }
                Gap()
                Field(R.string.account_id_hint, handle, !busy, KeyboardType.Ascii) {
                    handle = it.filterNot(Char::isWhitespace).lowercase().take(20)
                    error = 0
                }
                Gap()
                Field(R.string.account_nick_hint, nickname, !busy) { nickname = it.take(20); error = 0 }
            } else {
                AccountNote(R.string.account_reset_note)
                Gap()
                Field(R.string.account_email_label, email, !busy, KeyboardType.Email) { email = it.take(254); error = 0 }
                Gap()
                CodeRow(code, { code = it; error = 0 }, countdown.intValue, email.isNotBlank(), !busy) {
                    if (validEmail(email)) verify() else error = R.string.account_email
                }
            }
            Gap()
            PasswordField(if (register) R.string.account_pw_hint else R.string.account_new_password, password, !busy, true,
                { password = it; error = 0 }, ::submit)
            Gap()
            PasswordField(R.string.account_confirm, confirm, !busy, false, { confirm = it; error = 0 }, ::submit)
            AccountError(if (error != 0) stringResource(error) else null, Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(20.dp))
            AccountButton(
                text = stringResource(when {
                    submitting -> if (register) R.string.account_registering else R.string.account_resetting
                    register -> R.string.account_register
                    else -> R.string.account_reset
                }),
                onClick = ::submit,
                enabled = !busy && ready,
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Gap()
            LinkButton(if (register) R.string.account_have else R.string.account_back, Modifier.fillMaxWidth(), !busy) { closeSheet { switch(AuthSheet.SignIn) } }
            AgreementLine()
        }
    }
}

/** Link to the user agreement; a tap shows the full text in a dialog. */
@Composable
private fun AgreementLine() {
    var open by remember { mutableStateOf(false) }
    val name = stringResource(R.string.welcome_doc_terms)
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).clickable { open = true }.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.account_agreement), fontSize = 13.sp, color = ZeroTheme.colors.contentMuted)
        Text(name, fontSize = 13.sp, color = ZeroTheme.colors.accent)
    }
    if (open) ManagedDialog(onDismiss = { open = false }, title = name) {
        Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            stringResource(R.string.welcome_doc_terms_body).split("\n\n").forEachIndexed { index, section ->
                Text(section.substringBefore('\n'), modifier = Modifier.padding(top = if (index == 0) 0.dp else 16.dp),
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ZeroTheme.colors.content)
                Text(section.substringAfter('\n'), modifier = Modifier.padding(top = 4.dp),
                    fontSize = 13.sp, lineHeight = 21.sp, color = ZeroTheme.colors.contentMuted)
            }
        }
        Spacer(Modifier.height(20.dp))
        TextButton(stringResource(R.string.ok), { close { open = false } }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary)
    }
}

@Composable
internal fun AccountNote(id: Int, modifier: Modifier = Modifier, color: Color = ZeroTheme.colors.contentMuted) {
    Text(stringResource(id), modifier = modifier.fillMaxWidth(), fontSize = 13.sp, lineHeight = 21.sp, color = color)
}

/** Error line: expands when it appears, fades between texts and collapses when [text] is empty. */
@Composable
internal fun AccountError(text: String?, modifier: Modifier = Modifier) {
    val shown = rememberLastNonNull(text)
    Reveal(text != null) { FadingText(shown.orEmpty()) { AccountErrorBanner(it, modifier) } }
}

@Composable
private fun AccountErrorBanner(text: String, modifier: Modifier = Modifier) {
    val red = Color(0xFFE5453B)
    Box(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(red.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 13.sp, color = red)
    }
}

@Composable
private fun Gap() = Spacer(Modifier.height(12.dp))

@Composable
internal fun LinkButton(id: Int, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    AccountButton(stringResource(id), modifier, enabled, primary = false, onClick = onClick)
}

@Composable
internal fun Field(label: Int, value: String, enabled: Boolean, type: KeyboardType = KeyboardType.Text,
    edit: (String) -> Unit) {
    AccountInput(value, edit, label = stringResource(label), singleLine = true,
        enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next,
            autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun PasswordField(label: Int, value: String, enabled: Boolean, next: Boolean, edit: (String) -> Unit, done: () -> Unit) {
    PasswordField(value, edit, stringResource(label), enabled, if (next) ImeAction.Next else ImeAction.Done, done)
}

@Composable
internal fun Avatar(data: String, size: Modifier = Modifier.size(40.dp)) {
    val image = remember(data) {
        runCatching {
            val bytes = Base64.decode(data, Base64.DEFAULT)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth in 1..256 && options.outHeight in 1..256)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() else null
        }.getOrNull()
    }
    FadeOver(image, size.clip(CircleShape)) { picture ->
        if (picture != null) Image(picture, contentDescription = null)
        else Image(painterResource(R.drawable.avatar_default), contentDescription = null)
    }
}

internal fun encodeAvatar(context: Context, uri: Uri): String {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
    require(opts.outWidth > 0 && opts.outHeight > 0)
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 512) {
        opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
    }
    opts.inJustDecodeBounds = false
    val img = requireNotNull(context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) })
    val size = minOf(img.width, img.height)
    val square = Bitmap.createBitmap(img, (img.width-size)/2, (img.height-size)/2, size, size)
    val scaled = Bitmap.createScaledBitmap(square, 128, 128, true)
    val buffer = ByteArrayOutputStream()
    require(scaled.compress(Bitmap.CompressFormat.JPEG, 82, buffer) && buffer.size() <= 24576)
    return Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP)
}

internal fun accountError(error: String) = when (error) {
    "session" -> R.string.account_session
    "name_private" -> R.string.account_name_private
    "avatar" -> R.string.account_avatar
    "handle" -> R.string.account_handle
    "nickname" -> R.string.account_nickname
    "password" -> R.string.account_password
    "taken" -> R.string.account_taken
    "credentials" -> R.string.account_credentials
    "banned" -> R.string.account_banned
    "expired" -> R.string.account_expired
    "limited" -> R.string.account_limited
    "network" -> R.string.account_network
    "local" -> R.string.account_local
    "storage" -> R.string.account_storage
    "captcha" -> R.string.account_captcha
    "email" -> R.string.account_email
    "code" -> R.string.account_code
    "wait" -> R.string.account_wait
    "mail" -> R.string.account_mail
    "mail_quota" -> R.string.account_mail_quota
    "email_taken" -> R.string.account_email_taken
    "handle_blocked" -> R.string.account_handle_blocked
    "nickname_blocked" -> R.string.account_nickname_blocked
    "reset_none" -> R.string.account_reset_none
    "reset_wait" -> R.string.account_reset_wait
    "official_owner" -> R.string.account_official_owner
    else -> R.string.account_unavailable
}
