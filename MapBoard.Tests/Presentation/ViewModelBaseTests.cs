using MapBoard.Presentation.ViewModels;
using System.Collections.Generic;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// ViewModelBase 的契约：错误文案、HasError 联动、IsBusy，以及 Validate 的默认语义。
    /// </summary>
    public class ViewModelBaseTests
    {
        private sealed class SampleViewModel : ViewModelBase
        {
            public bool Result { get; set; } = true;

            public string LastError { get; private set; }

            public override bool Validate()
            {
                if (Result)
                {
                    ClearError();
                }
                else
                {
                    SetError("校验失败");
                }
                LastError = ErrorMessage;
                return Result;
            }

            public void SetBusy(bool busy) => IsBusy = busy;

            public void SetErrorWithFallback(string message, string fallback) => SetError(message, fallback);

            public void SetNullError() => SetError((string)null);
        }

        [Fact]
        public void NewViewModel_HasNoErrorAndIsNotBusy()
        {
            SampleViewModel vm = new SampleViewModel();

            Assert.False(vm.HasError);
            Assert.Null(vm.ErrorMessage);
            Assert.False(vm.IsBusy);
        }

        [Fact]
        public void SetError_RaisesErrorMessageAndHasError()
        {
            SampleViewModel vm = new SampleViewModel();
            List<string> names = new List<string>();
            vm.PropertyChanged += (sender, e) => names.Add(e.PropertyName);

            vm.Result = false;
            Assert.False(vm.Validate());
            Assert.Equal("校验失败", vm.ErrorMessage);
            Assert.True(vm.HasError);
            Assert.Contains(nameof(ViewModelBase.ErrorMessage), names);
            Assert.Contains(nameof(ViewModelBase.HasError), names);
        }

        [Fact]
        public void ClearError_ResetsBothFlags()
        {
            SampleViewModel vm = new SampleViewModel { Result = false };
            vm.Validate();

            vm.Result = true;
            Assert.True(vm.Validate());

            Assert.Null(vm.ErrorMessage);
            Assert.False(vm.HasError);
        }

        [Fact]
        public void IsBusy_IsNotified()
        {
            SampleViewModel vm = new SampleViewModel();
            List<string> names = new List<string>();
            vm.PropertyChanged += (sender, e) => names.Add(e.PropertyName);

            vm.SetBusy(true);

            Assert.True(vm.IsBusy);
            Assert.Contains(nameof(ViewModelBase.IsBusy), names);
        }

        [Fact]
        public void SetErrorWithFallback_UsesFallbackOnlyWhenMessageEmpty()
        {
            SampleViewModel vm = new SampleViewModel();

            vm.SetErrorWithFallback("有话说", "兜底");
            Assert.Equal("有话说", vm.ErrorMessage);

            vm.SetErrorWithFallback("", "兜底");
            Assert.Equal("兜底", vm.ErrorMessage);
        }

        [Fact]
        public void SetNullError_ClearsInsteadOfThrowing()
        {
            SampleViewModel vm = new SampleViewModel();
            vm.SetErrorWithFallback("有话说", "兜底");

            vm.SetNullError();

            Assert.Null(vm.ErrorMessage);
            Assert.False(vm.HasError);
        }
    }
}
