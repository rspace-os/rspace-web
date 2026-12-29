import { faPencilAlt } from "@fortawesome/free-solid-svg-icons/faPencilAlt";
import { FontAwesomeIcon } from "@fortawesome/react-fontawesome";
import Box from "@mui/material/Box";
import Button from "@mui/material/Button";
import Card from "@mui/material/Card";
import CardActions from "@mui/material/CardActions";
import CardContent from "@mui/material/CardContent";
import CardHeader from "@mui/material/CardHeader";
import Checkbox from "@mui/material/Checkbox";
import FormControlLabel from "@mui/material/FormControlLabel";
import IconButton from "@mui/material/IconButton";
import Snackbar from "@mui/material/Snackbar";
import SnackbarContent from "@mui/material/SnackbarContent";
import { ThemeProvider } from "@mui/material/styles";
import TextField from "@mui/material/TextField";
import Tooltip from "@mui/material/Tooltip";
import Typography from "@mui/material/Typography";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import React from "react";
import axios from "@/common/axios";
import i18n from "../../../modules/common/i18n";
import { CardWrapper } from "../../../styles/CommonStyles";
import theme from "../../../theme";
import { getErrorMessage } from "../../../util/error";

/** Group.MAX_PROFILE_LENGTH: the server abbreviates longer text, so the field stops there. */
const MAX_PROFILE_LENGTH = 255;

// biome-ignore lint/suspicious/noExplicitAny: initial biome migration
class GroupEditBar extends React.Component<any, any> {
  // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
  constructor(props: any) {
    super(props);
    this.state = {
      toast: false,
      editing: false,
      saving: false,
      group_id: props.domContainer.getAttribute("data-group-id"),
      can_edit: props.domContainer.getAttribute("data-can-edit") === "true",
      profile_text: props.domContainer.getAttribute("data-profile-text"),
      pi_can_edit_permission: props.domContainer.getAttribute("data-can-editpieditallchioce") === "true",
      pi_can_edit_value: props.domContainer.getAttribute("data-pieditallchoicevalue") === "true",
      profile_hiding_enabled: props.domContainer.getAttribute("data-profile-hiding-enabled") === "true",
      can_hide_profile: props.domContainer.getAttribute("data-can-hide-group-profile") === "true",
      profile_is_hidden: props.domContainer.getAttribute("data-group-private-profile") === "true",
      default_text: i18n.t("profile.groups.editBar.noProfile"),
      errorMessage: "",
    };

    this.savedProfileText = this.state.profile_text;
    this.savedPiCanEditValue = this.state.pi_can_edit_value;
    this.savedProfileIsHidden = this.state.profile_is_hidden;
    this.handleChange = this.handleChange.bind(this);
  }

  /** The profile text as last saved; the data-profile-text attribute is not updated after a save. */
  savedProfileText: string | null;
  /** Last saved "PI can edit all" and "Hide the group" values; their data attributes are not updated either. */
  savedPiCanEditValue: boolean;
  savedProfileIsHidden: boolean;

  // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
  handleChange(event: any) {
    this.setState({ profile_text: event.target.value });
  }

  // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
  handleSwitch = (name: any) => (event: any) => {
    this.setState({ [name]: event.target.checked });
  };

  // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
  submitForm = async (event: any) => {
    event.preventDefault();
    if (this.state.saving) return;
    // Save, Cancel and the fields stay disabled until every request settles, so Cancel can't restore values
    // that a pending request then saves, and a second click can't post again.
    this.setState({ saving: true });
    const requests: Array<Promise<boolean>> = [];
    const onRequestError = (error: unknown) => {
      this.handleError(getErrorMessage(error, i18n.t("apiErrors.unknown")));
      return false;
    };

    if (this.state.can_edit && this.state.profile_text !== this.savedProfileText) {
      const newProfile = this.state.profile_text;
      const data = new FormData();
      data.set("newProfile", newProfile);
      requests.push(
        axios
          .post<{ data: boolean | null; errorMsg?: { errorMessages?: Array<string> } | null }>(
            `/groups/editProfile/${this.state.group_id}`,
            data,
          )
          .then((response) => {
            if (response.data.data === true) {
              this.savedProfileText = newProfile;
              return true;
            }
            this.showToast(response.data.errorMsg?.errorMessages?.join(" ") || i18n.t("apiErrors.unknown"));
            return false;
          })
          .catch(onRequestError),
      );
    }

    if (this.state.pi_can_edit_permission && this.state.pi_can_edit_value !== this.savedPiCanEditValue) {
      const piCanEditValue = this.state.pi_can_edit_value;
      const data = new FormData();
      data.set("canPIEditAll", piCanEditValue);
      requests.push(
        axios
          .post(`/groups/ajax/admin/changePiCanEditAll/${this.state.group_id}`, data)
          .then(() => {
            this.savedPiCanEditValue = piCanEditValue;
            return true;
          })
          .catch(onRequestError),
      );
    }

    if (
      this.state.can_hide_profile &&
      this.state.profile_hiding_enabled &&
      this.state.profile_is_hidden !== this.savedProfileIsHidden
    ) {
      const profileIsHidden = this.state.profile_is_hidden;
      const data = new FormData();
      data.set("hideProfile", profileIsHidden);
      requests.push(
        axios
          .post(`/groups/ajax/admin/changeHideProfileSetting/${this.state.group_id}`, data)
          .then(() => {
            this.savedProfileIsHidden = profileIsHidden;
            return true;
          })
          .catch(onRequestError),
      );
    }

    const results = await Promise.all(requests);
    this.setState({ saving: false, ...(results.every(Boolean) ? { editing: false } : {}) });
  };

  handleError = (error: string) => {
    this.showToast(i18n.t("profile.groups.editBar.errorMessage", { error }));
  };

  showToast = (message: string) => {
    this.setState({ toast: true, errorMessage: message });
  };

  handleClickEdit = () => {
    this.setState({ editing: true });
  };

  handleClickClose = () => {
    this.setState({
      editing: false,
      profile_text: this.savedProfileText,
      pi_can_edit_value: this.savedPiCanEditValue,
      profile_is_hidden: this.savedProfileIsHidden,
    });
  };

  closeToast = () => {
    this.setState({ toast: false });
  };

  render() {
    return (
      <StyledEngineProvider injectFirst enableCssLayer>
        <ThemeProvider theme={theme}>
          <CardWrapper>
            <Card>
              <CardHeader
                subheader={i18n.t("profile.groups.editBar.subheader")}
                action={
                  !this.state.editing &&
                  this.state.can_edit && (
                    <Tooltip title={i18n.t("profile.groups.editBar.editTooltip")}>
                      <IconButton
                        onClick={this.handleClickEdit}
                        sx={{ fontSize: "18px", width: "auto" }}
                        data-test-id="button-edit-profile"
                      >
                        <FontAwesomeIcon icon={faPencilAlt} />
                      </IconButton>
                    </Tooltip>
                  )
                }
              />
              <CardContent>
                {this.state.editing ? (
                  <TextField
                    variant="standard"
                    value={this.state.profile_text}
                    onChange={this.handleChange}
                    placeholder={i18n.t("profile.groups.editBar.placeholder")}
                    multiline={true}
                    maxRows={4}
                    fullWidth
                    label={i18n.t("profile.groups.editBar.profileDescription")}
                    margin="dense"
                    data-test-id="profile-description"
                    disabled={this.state.saving}
                    helperText={`${this.state.profile_text?.length ?? 0}/${MAX_PROFILE_LENGTH}`}
                    slotProps={{
                      htmlInput: {
                        "aria-label": i18n.t("profile.groups.editBar.profileDescription"),
                        maxLength: MAX_PROFILE_LENGTH,
                      },
                    }}
                  />
                ) : (
                  <Box data-test-id="profile-description" sx={{ marginTop: "8px", marginBottom: "4px" }}>
                    <Typography variant="caption" component="div">
                      {i18n.t("profile.groups.editBar.profileDescription")}
                    </Typography>
                    {this.state.profile_text ? (
                      <Typography sx={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>
                        {this.state.profile_text}
                      </Typography>
                    ) : (
                      <Typography color="text.secondary">{this.state.default_text}</Typography>
                    )}
                  </Box>
                )}
                {(this.state.pi_can_edit_permission || this.state.pi_can_edit_value) && (
                  <Box sx={{ marginTop: "10px" }}>
                    <FormControlLabel
                      sx={{ width: "100%" }}
                      control={
                        <Checkbox
                          {...({
                            disabled: !this.state.editing || this.state.saving || !this.state.pi_can_edit_permission,
                            onChange: this.handleSwitch("pi_can_edit_value"),
                            color: "primary",
                            checked: this.state.pi_can_edit_value,
                            margin: "dense",
                            "data-test-id": "pi-can-edit",
                            // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
                          } as any)}
                        />
                      }
                      label={i18n.t("profile.groups.editBar.piCanEdit")}
                    />
                  </Box>
                )}
                {this.state.profile_hiding_enabled && (this.state.can_hide_profile || this.state.profile_is_hidden) && (
                  <Box sx={{ marginTop: "10px" }}>
                    <FormControlLabel
                      sx={{ width: "100%" }}
                      control={
                        <Checkbox
                          {...({
                            disabled: !this.state.can_hide_profile || !this.state.editing || this.state.saving,
                            onChange: this.handleSwitch("profile_is_hidden"),
                            color: "primary",
                            checked: this.state.profile_is_hidden,
                            margin: "dense",
                            "data-test-id": "profile-is-hidden",
                            // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
                          } as any)}
                        />
                      }
                      label={i18n.t("profile.groups.editBar.hideGroup")}
                    />
                  </Box>
                )}
              </CardContent>
              {this.state.editing && (
                <CardActions sx={{ display: "flex", justifyContent: "flex-end" }}>
                  <Button
                    onClick={this.handleClickClose}
                    disabled={this.state.saving}
                    data-test-id="button-cancel-edit"
                  >
                    {i18n.t("actions.cancel")}
                  </Button>
                  <Button
                    onClick={this.submitForm}
                    disabled={this.state.saving}
                    variant="contained"
                    color="primary"
                    data-test-id="button-save-edit"
                  >
                    {i18n.t("actions.save")}
                  </Button>
                </CardActions>
              )}
            </Card>
          </CardWrapper>
          <Snackbar
            anchorOrigin={{
              vertical: "top",
              horizontal: "right",
            }}
            open={this.state.toast}
            autoHideDuration={6000}
            onClose={this.closeToast}
          >
            <SnackbarContent
              {...({
                onClose: this.closeToast,
                message: this.state.errorMessage,
                // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
              } as any)}
            />
          </Snackbar>
        </ThemeProvider>
      </StyledEngineProvider>
    );
  }
}

export default GroupEditBar;
