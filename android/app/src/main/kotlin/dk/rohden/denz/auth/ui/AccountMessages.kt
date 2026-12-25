package dk.rohden.denz.auth.ui

import dk.rohden.denz.R
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.designsystem.MessagePrompt

fun AccountState.Message.toPrompt(): MessagePrompt =
    when (kind) {
        AccountState.MessageKind.Offline -> {
            MessagePrompt(id, R.string.account_message_offline, R.string.account_try_again)
        }

        AccountState.MessageKind.CloudUnavailable -> {
            MessagePrompt(id, R.string.account_message_cloud_unavailable, R.string.account_try_again)
        }

        AccountState.MessageKind.Failed -> {
            MessagePrompt(id, R.string.account_message_failed, R.string.account_try_again)
        }

        AccountState.MessageKind.RemovalPending -> {
            MessagePrompt(id, R.string.account_message_removal_pending, R.string.account_try_again)
        }

        AccountState.MessageKind.SignOutFailed -> {
            MessagePrompt(id, R.string.account_message_failed)
        }

        AccountState.MessageKind.DifferentAccount -> {
            MessagePrompt(id, R.string.account_message_different_account)
        }

        AccountState.MessageKind.DeletionOffline -> {
            MessagePrompt(id, R.string.account_deletion_offline)
        }

        AccountState.MessageKind.DeletionDifferentAccount -> {
            MessagePrompt(id, R.string.account_deletion_different_account)
        }

        AccountState.MessageKind.DeletionFailed -> {
            MessagePrompt(id, R.string.account_message_failed)
        }

        AccountState.MessageKind.AccountDeleted -> {
            MessagePrompt(id, R.string.account_message_deleted)
        }

        AccountState.MessageKind.DeletedElsewhere -> {
            MessagePrompt(id, R.string.account_message_deleted_elsewhere)
        }

        AccountState.MessageKind.SignInToDeletedAccount -> {
            MessagePrompt(id, R.string.account_message_sign_in_deleted)
        }
    }
