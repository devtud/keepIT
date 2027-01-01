using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.Mvc.Filters;

namespace keepITCore.Auth.Oidc;

/// <summary>Refuses the endpoint (403) on a server whose only way in is single sign-on.</summary>
[AttributeUsage(AttributeTargets.Method)]
public sealed class RequiresPasswordLoginAttribute : Attribute, IResourceFilter
{
    public void OnResourceExecuting(ResourceExecutingContext context)
    {
        if (!OidcOptions.PasswordLoginAllowed(context.HttpContext.RequestServices.GetRequiredService<IConfiguration>()))
            context.Result = new ObjectResult(new { error = "This server uses single sign-on. Passwords are switched off." })
            {
                StatusCode = StatusCodes.Status403Forbidden,
            };
    }

    public void OnResourceExecuted(ResourceExecutedContext context) { }
}
