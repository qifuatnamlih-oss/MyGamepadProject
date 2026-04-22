using System;
using Nefarius.ViGEm.Client.Targets;

Console.WriteLine("Enum values for Xbox360Axis:");
foreach (var name in Enum.GetNames(typeof(Xbox360Axis)))
{
    Console.WriteLine(name);
}
